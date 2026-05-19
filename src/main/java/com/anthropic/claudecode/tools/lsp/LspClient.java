package com.anthropic.claudecode.tools.lsp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;

/**
 * JSON-RPC LSP client over stdio with Content-Length framing.
 *
 * <p>Supports the three operations exposed to the model: {@code textDocument/hover},
 * {@code textDocument/definition}, and diagnostics (collected from
 * {@code textDocument/publishDiagnostics} notifications). Open documents are tracked so
 * we send {@code didOpen} exactly once per file.
 *
 * <p>Diagnostics are cached per URI; {@link #diagnostics(String)} returns whatever the
 * server has published so far (waiting briefly on first call to give the server time to
 * analyze).
 */
public final class LspClient {

    private static final long REQUEST_TIMEOUT_SECONDS = 20;
    private static final long DIAG_WAIT_MS = 1500;

    private final LspServerConfig cfg;
    private final ObjectMapper json;
    private final AtomicLong nextId = new AtomicLong(1);
    private final ConcurrentHashMap<Long, CompletableFuture<JsonNode>> pending = new ConcurrentHashMap<>();
    private final Map<String, JsonNode> diagnostics = new ConcurrentHashMap<>();
    private final Set<String> openFiles = new HashSet<>();

    private Process process;
    private OutputStream out;
    private BufferedInputStream in;
    private Thread reader;
    private volatile boolean closed;

    public LspClient(LspServerConfig cfg, ObjectMapper json) {
        this.cfg = cfg;
        this.json = json;
    }

    public String serverName() { return cfg.name(); }
    public List<String> extensions() { return cfg.fileExtensions(); }

    public synchronized void start(Path workspace) throws IOException {
        if (process != null) return;
        List<String> cmd = new ArrayList<>();
        cmd.add(cfg.command());
        cmd.addAll(cfg.args());
        process = new ProcessBuilder(cmd).redirectErrorStream(false).start();
        out = process.getOutputStream();
        in = new BufferedInputStream(process.getInputStream());
        // Drain stderr to prevent the child from blocking on a full pipe.
        Thread drain = new Thread(() -> {
            try (var es = process.getErrorStream()) {
                byte[] buf = new byte[4096];
                while (es.read(buf) >= 0) { /* discard */ }
            } catch (IOException ignore) { /* end of stream */ }
        }, "lsp-stderr-" + cfg.name());
        drain.setDaemon(true);
        drain.start();
        reader = new Thread(this::readLoop, "lsp-reader-" + cfg.name());
        reader.setDaemon(true);
        reader.start();
        initialize(workspace);
    }

    private void initialize(Path workspace) throws IOException {
        ObjectNode params = json.createObjectNode();
        params.put("processId", ProcessHandle.current().pid());
        params.put("rootUri", workspace.toUri().toString());
        params.set("capabilities", json.createObjectNode());
        params.set("workspaceFolders", json.createArrayNode().add(
                json.createObjectNode()
                        .put("uri", workspace.toUri().toString())
                        .put("name", workspace.getFileName() == null ? "root" : workspace.getFileName().toString())
        ));
        request("initialize", params);
        sendNotification("initialized", json.createObjectNode());
    }

    public synchronized void didOpen(Path file) throws IOException {
        String uri = file.toUri().toString();
        if (openFiles.contains(uri)) return;
        String text = Files.readString(file);
        ObjectNode params = json.createObjectNode();
        ObjectNode doc = params.putObject("textDocument");
        doc.put("uri", uri);
        doc.put("languageId", languageIdFor(file));
        doc.put("version", 1);
        doc.put("text", text);
        sendNotification("textDocument/didOpen", params);
        openFiles.add(uri);
    }

    public JsonNode hover(Path file, int line, int character) throws IOException {
        didOpen(file);
        ObjectNode p = positionParams(file, line, character);
        return request("textDocument/hover", p);
    }

    public JsonNode definition(Path file, int line, int character) throws IOException {
        didOpen(file);
        ObjectNode p = positionParams(file, line, character);
        return request("textDocument/definition", p);
    }

    public JsonNode diagnostics(Path file) throws IOException {
        didOpen(file);
        String uri = file.toUri().toString();
        long deadline = System.currentTimeMillis() + DIAG_WAIT_MS;
        while (!diagnostics.containsKey(uri) && System.currentTimeMillis() < deadline) {
            try { Thread.sleep(50); } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return diagnostics.getOrDefault(uri, json.createArrayNode());
    }

    private ObjectNode positionParams(Path file, int line, int character) {
        ObjectNode p = json.createObjectNode();
        p.putObject("textDocument").put("uri", file.toUri().toString());
        ObjectNode pos = p.putObject("position");
        pos.put("line", line);
        pos.put("character", character);
        return p;
    }

    private JsonNode request(String method, JsonNode params) throws IOException {
        long id = nextId.getAndIncrement();
        ObjectNode req = json.createObjectNode();
        req.put("jsonrpc", "2.0");
        req.put("id", id);
        req.put("method", method);
        req.set("params", params == null ? json.createObjectNode() : params);
        CompletableFuture<JsonNode> fut = new CompletableFuture<>();
        pending.put(id, fut);
        try {
            writeMessage(req);
            return fut.get(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("LSP request interrupted", e);
        } catch (TimeoutException e) {
            throw new IOException("LSP '" + method + "' timed out");
        } catch (ExecutionException e) {
            Throwable c = e.getCause();
            if (c instanceof IOException io) throw io;
            throw new IOException("LSP '" + method + "' failed: " + c.getMessage(), c);
        } finally {
            pending.remove(id);
        }
    }

    private void sendNotification(String method, JsonNode params) throws IOException {
        ObjectNode note = json.createObjectNode();
        note.put("jsonrpc", "2.0");
        note.put("method", method);
        note.set("params", params == null ? json.createObjectNode() : params);
        writeMessage(note);
    }

    private synchronized void writeMessage(JsonNode msg) throws IOException {
        byte[] body = json.writeValueAsBytes(msg);
        String header = "Content-Length: " + body.length + "\r\n\r\n";
        out.write(header.getBytes(StandardCharsets.US_ASCII));
        out.write(body);
        out.flush();
    }

    private void readLoop() {
        try {
            while (!closed) {
                Map<String, String> headers = readHeaders();
                if (headers == null) break;
                String lenStr = headers.get("Content-Length");
                if (lenStr == null) continue;
                int len = Integer.parseInt(lenStr.trim());
                byte[] body = in.readNBytes(len);
                if (body.length < len) break;
                JsonNode msg = json.readTree(body);
                dispatch(msg);
            }
        } catch (IOException ignore) {
            /* shutdown */
        } finally {
            pending.values().forEach(f -> f.completeExceptionally(new IOException("LSP closed")));
        }
    }

    /**
     * Reads LSP message headers up to the blank-line separator.
     *
     * <p>LSP specifies headers as ASCII (Content-Length, Content-Type:
     * application/vscode-jsonrpc; charset=utf-8). A conformant server will never emit
     * a byte &gt; 127 here. We fail loud rather than silently widening high bytes via
     * {@code (char) b}, which would produce mojibake in any error message we built
     * from the header value.
     */
    private Map<String, String> readHeaders() throws IOException {
        Map<String, String> headers = new HashMap<>();
        StringBuilder line = new StringBuilder();
        int prev = -1;
        while (true) {
            int b = in.read();
            if (b < 0) return null;
            if (b > 127) {
                throw new IOException("LSP header contained non-ASCII byte 0x" + Integer.toHexString(b));
            }
            if (prev == '\r' && b == '\n') {
                String l = line.substring(0, line.length() - 1);
                if (l.isEmpty()) return headers;
                int colon = l.indexOf(':');
                if (colon > 0) headers.put(l.substring(0, colon), l.substring(colon + 1).trim());
                line.setLength(0);
            } else {
                line.append((char) b);
            }
            prev = b;
        }
    }

    private void dispatch(JsonNode msg) {
        JsonNode idNode = msg.path("id");
        if (idNode.isNumber()) {
            long id = idNode.asLong();
            CompletableFuture<JsonNode> fut = pending.get(id);
            if (fut == null) return;
            if (msg.has("error")) {
                JsonNode err = msg.path("error");
                fut.completeExceptionally(new IOException("LSP error " + err.path("code").asInt()
                        + ": " + err.path("message").asText()));
            } else {
                fut.complete(msg.path("result"));
            }
            return;
        }
        // Notification.
        if ("textDocument/publishDiagnostics".equals(msg.path("method").asText())) {
            String uri = msg.path("params").path("uri").asText("");
            JsonNode diags = msg.path("params").path("diagnostics");
            if (!uri.isEmpty()) diagnostics.put(uri, diags);
        }
    }

    private static String languageIdFor(Path file) {
        String n = file.getFileName().toString();
        int dot = n.lastIndexOf('.');
        return dot < 0 ? "plaintext" : n.substring(dot + 1).toLowerCase();
    }

    public void close() {
        closed = true;
        try { if (out != null) out.close(); } catch (IOException ignore) { /* closing */ }
        if (reader != null) reader.interrupt();
        if (process != null) {
            process.destroy();
            try {
                if (!process.waitFor(2, TimeUnit.SECONDS)) process.destroyForcibly();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                process.destroyForcibly();
            }
        }
    }
}
