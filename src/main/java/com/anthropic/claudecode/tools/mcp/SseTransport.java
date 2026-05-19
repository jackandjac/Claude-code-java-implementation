package com.anthropic.claudecode.tools.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Minimal SSE transport for MCP HTTP+SSE servers.
 *
 * <p>Wire protocol:
 * <ul>
 *   <li>Open a GET to the configured URL with {@code Accept: text/event-stream}.</li>
 *   <li>The server's first SSE event carries {@code event: endpoint} and a {@code data:} line
 *       containing the relative URL to which we POST JSON-RPC requests.</li>
 *   <li>Subsequent server messages arrive as {@code event: message} with the JSON-RPC body in
 *       {@code data:}.</li>
 *   <li>{@link #send} POSTs the JSON-RPC message to the endpoint URL.</li>
 * </ul>
 *
 * <p>This is the legacy MCP HTTP transport. Newer servers may use the streamable-HTTP
 * variant; supporting both is out of scope for v2.
 */
public final class SseTransport implements McpTransport {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(20);

    private final McpServerConfig cfg;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build();
    private final LinkedBlockingQueue<JsonNode> incoming = new LinkedBlockingQueue<>();
    private volatile URI postEndpoint;
    private volatile boolean closed;
    private volatile Thread readerThread;

    public SseTransport(McpServerConfig cfg, ObjectMapper json) {
        this.cfg = cfg;
        this.json = json;
    }

    @Override
    public synchronized void open() throws IOException {
        if (readerThread != null) return;
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(cfg.url()))
                .header("Accept", "text/event-stream")
                .GET();
        cfg.headers().forEach(b::header);
        HttpRequest req = b.build();

        HttpResponse<java.io.InputStream> resp;
        try {
            resp = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("SSE open interrupted", e);
        }
        if (resp.statusCode() / 100 != 2) {
            // Don't leak the response body on non-2xx; the BodyHandlers.ofInputStream
            // contract leaves it open until consumed or closed.
            try { resp.body().close(); } catch (IOException ignore) { /* best effort */ }
            throw new IOException("SSE open failed: HTTP " + resp.statusCode());
        }

        Thread t = new Thread(() -> readLoop(resp.body()), "mcp-sse-" + cfg.name());
        t.setDaemon(true);
        readerThread = t;
        t.start();

        // Wait briefly for the endpoint event before allowing send().
        long deadline = System.currentTimeMillis() + CONNECT_TIMEOUT.toMillis();
        while (postEndpoint == null && System.currentTimeMillis() < deadline && !closed) {
            try { Thread.sleep(20); } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("interrupted waiting for endpoint event", e);
            }
        }
        if (postEndpoint == null) throw new IOException("SSE server did not send endpoint event");
    }

    private void readLoop(java.io.InputStream body) {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8))) {
            String event = "message";
            StringBuilder data = new StringBuilder();
            String line;
            while (!closed && (line = r.readLine()) != null) {
                if (line.isEmpty()) {
                    if (!data.isEmpty()) {
                        dispatch(event, data.toString());
                        data.setLength(0);
                    }
                    event = "message";
                    continue;
                }
                if (line.startsWith(":")) continue; // comment
                int colon = line.indexOf(':');
                String field = colon < 0 ? line : line.substring(0, colon);
                String value = colon < 0 ? "" : line.substring(colon + 1);
                if (value.startsWith(" ")) value = value.substring(1);
                switch (field) {
                    case "event" -> event = value;
                    case "data" -> {
                        if (!data.isEmpty()) data.append('\n');
                        data.append(value);
                    }
                    default -> { /* id, retry: ignored */ }
                }
            }
        } catch (IOException ignore) {
            /* stream closed */
        }
    }

    private void dispatch(String event, String data) {
        if ("endpoint".equals(event)) {
            URI base = URI.create(cfg.url());
            postEndpoint = base.resolve(data);
            return;
        }
        try {
            JsonNode node = json.readTree(data);
            incoming.offer(node);
        } catch (IOException ignore) { /* malformed event */ }
    }

    @Override
    public void send(JsonNode message) throws IOException {
        URI ep = postEndpoint;
        if (ep == null) throw new IOException("SSE transport not ready");
        HttpRequest.Builder b = HttpRequest.newBuilder(ep)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(message)));
        cfg.headers().forEach(b::header);
        try {
            HttpResponse<Void> r = http.send(b.build(), HttpResponse.BodyHandlers.discarding());
            if (r.statusCode() / 100 != 2) throw new IOException("MCP POST failed: HTTP " + r.statusCode());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("send interrupted", e);
        }
    }

    @Override
    public JsonNode receive() throws IOException {
        try {
            JsonNode n = incoming.poll(60, TimeUnit.SECONDS);
            return n;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("receive interrupted", e);
        }
    }

    @Override
    public void close() {
        closed = true;
        if (readerThread != null) readerThread.interrupt();
    }

    // Keep the field referenced to avoid "unused" warnings.
    @SuppressWarnings("unused")
    private Map<String, String> headersForTest() { return cfg.headers(); }
}
