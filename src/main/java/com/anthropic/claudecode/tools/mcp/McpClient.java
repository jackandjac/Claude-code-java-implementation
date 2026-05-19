package com.anthropic.claudecode.tools.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;

/**
 * JSON-RPC 2.0 client for one MCP server.
 *
 * <p>{@link #initialize} sends the handshake and returns when the server replies with its
 * capabilities. After that, {@link #request(String, JsonNode)} is the only entry point —
 * {@code tools/list}, {@code tools/call}, {@code resources/list}, {@code resources/read}
 * are all just methods on this RPC layer.
 *
 * <p>The reader thread parses incoming messages: replies are routed to the matching pending
 * future; server-initiated notifications are dropped (we do not implement server→client
 * tool calls in v2).
 */
public final class McpClient {

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(60);
    private static final String PROTOCOL_VERSION = "2024-11-05";

    private final McpTransport transport;
    private final ObjectMapper json;
    private final String serverName;
    private final AtomicLong nextId = new AtomicLong(1);
    private final ConcurrentHashMap<Long, CompletableFuture<JsonNode>> pending = new ConcurrentHashMap<>();
    private volatile Thread reader;
    private volatile boolean closed;
    private volatile JsonNode serverCapabilities;

    public McpClient(String serverName, McpTransport transport, ObjectMapper json) {
        this.serverName = serverName;
        this.transport = transport;
        this.json = json;
    }

    public String serverName() { return serverName; }

    public JsonNode serverCapabilities() { return serverCapabilities; }

    public synchronized void initialize() throws IOException {
        transport.open();
        reader = new Thread(this::readLoop, "mcp-client-" + serverName);
        reader.setDaemon(true);
        reader.start();

        ObjectNode params = json.createObjectNode();
        params.put("protocolVersion", PROTOCOL_VERSION);
        ObjectNode caps = params.putObject("capabilities");
        caps.putObject("roots");
        ObjectNode info = params.putObject("clientInfo");
        info.put("name", "claude-code-java");
        info.put("version", "0.2.0");

        JsonNode result = doRequest("initialize", params);
        this.serverCapabilities = result.path("capabilities");

        // Required: send the "initialized" notification per MCP spec.
        ObjectNode note = json.createObjectNode();
        note.put("jsonrpc", "2.0");
        note.put("method", "notifications/initialized");
        note.set("params", json.createObjectNode());
        transport.send(note);
    }

    public JsonNode request(String method, JsonNode params) throws IOException {
        return doRequest(method, params);
    }

    private JsonNode doRequest(String method, JsonNode params) throws IOException {
        long id = nextId.getAndIncrement();
        ObjectNode req = json.createObjectNode();
        req.put("jsonrpc", "2.0");
        req.put("id", id);
        req.put("method", method);
        if (params != null) req.set("params", params); else req.set("params", json.createObjectNode());

        CompletableFuture<JsonNode> fut = new CompletableFuture<>();
        pending.put(id, fut);
        try {
            transport.send(req);
            return fut.get(REQUEST_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("MCP request interrupted", e);
        } catch (TimeoutException e) {
            throw new IOException("MCP request '" + method + "' timed out");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof IOException io) throw io;
            throw new IOException("MCP request '" + method + "' failed: " + cause.getMessage(), cause);
        } finally {
            pending.remove(id);
        }
    }

    private void readLoop() {
        try {
            while (!closed) {
                JsonNode msg = transport.receive();
                if (msg == null) break;
                JsonNode idNode = msg.path("id");
                if (idNode.isNumber()) {
                    long id = idNode.asLong();
                    CompletableFuture<JsonNode> fut = pending.get(id);
                    if (fut == null) continue;
                    if (msg.has("error")) {
                        JsonNode err = msg.path("error");
                        fut.completeExceptionally(new IOException(
                                "MCP error " + err.path("code").asInt() + ": " + err.path("message").asText()));
                    } else {
                        fut.complete(msg.path("result"));
                    }
                }
                // Notifications (no id) are ignored in v2.
            }
        } catch (IOException ignore) {
            /* transport closed */
        } finally {
            pending.values().forEach(f -> f.completeExceptionally(new IOException("transport closed")));
        }
    }

    public void close() {
        closed = true;
        try { transport.close(); } catch (Exception ignore) { /* closing */ }
        if (reader != null) reader.interrupt();
    }

    /** Convenience wrapper around {@code tools/list}. */
    public JsonNode listTools() throws IOException { return request("tools/list", null); }

    /** Convenience wrapper around {@code tools/call}. */
    public JsonNode callTool(String name, JsonNode args) throws IOException {
        ObjectNode params = json.createObjectNode();
        params.put("name", name);
        params.set("arguments", args == null ? json.createObjectNode() : args);
        return request("tools/call", params);
    }

    /** Convenience wrapper around {@code resources/list}. */
    public JsonNode listResources() throws IOException { return request("resources/list", null); }

    /** Convenience wrapper around {@code resources/read}. */
    public JsonNode readResource(String uri) throws IOException {
        ObjectNode params = json.createObjectNode();
        params.put("uri", uri);
        return request("resources/read", params);
    }

    // Avoid unused-import flagging by keeping Map referenced.
    @SuppressWarnings("unused")
    private Map<String, ?> nothing() { return Map.of(); }
}
