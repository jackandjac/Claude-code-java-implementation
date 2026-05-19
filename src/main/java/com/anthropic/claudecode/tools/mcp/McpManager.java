package com.anthropic.claudecode.tools.mcp;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolRegistry;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Connects MCP servers and registers their tools with the local {@link ToolRegistry}.
 *
 * <p>{@link #connectAll} opens each server, runs the initialize handshake, fetches the
 * tool list, and registers an {@link McpToolAdapter} per remote tool. Failures on one
 * server do not affect others: the failure message is captured for later inspection via
 * {@link #failures()}.
 */
public final class McpManager {

    private final ObjectMapper json;
    private final Map<String, McpClient> clients = new LinkedHashMap<>();
    private final Map<String, String> failures = new LinkedHashMap<>();

    public McpManager(ObjectMapper json) { this.json = json; }

    public Collection<McpClient> clients() { return clients.values(); }
    public McpClient client(String name) { return clients.get(name); }
    public Map<String, String> failures() { return Map.copyOf(failures); }

    public void connectAll(List<McpServerConfig> configs, ToolRegistry registry) {
        for (McpServerConfig cfg : configs) {
            try {
                McpClient c = connectOne(cfg);
                clients.put(cfg.name(), c);
                registerTools(c, registry);
            } catch (Exception e) {
                failures.put(cfg.name(), e.getClass().getSimpleName() + ": " + e.getMessage());
            }
        }
    }

    private McpClient connectOne(McpServerConfig cfg) throws IOException {
        McpTransport transport = switch (cfg.type()) {
            case "stdio" -> new StdioTransport(cfg, json);
            case "sse", "http" -> new SseTransport(cfg, json);
            default -> throw new IOException("Unsupported MCP transport: " + cfg.type());
        };
        McpClient c = new McpClient(cfg.name(), transport, json);
        c.initialize();
        return c;
    }

    private void registerTools(McpClient client, ToolRegistry registry) throws IOException {
        JsonNode result = client.listTools();
        JsonNode tools = result.path("tools");
        if (!tools.isArray()) return;
        for (JsonNode t : tools) {
            String name = t.path("name").asText("");
            if (name.isEmpty()) continue;
            String desc = t.path("description").asText("");
            Map<String, Object> schema = jsonToMap(t.path("inputSchema"));
            Tool adapter = new McpToolAdapter(client, name, desc, schema);
            registry.register(adapter);
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> jsonToMap(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return Map.of("type", "object", "properties", Map.of());
        }
        try {
            return json.convertValue(node, Map.class);
        } catch (Exception e) {
            return Map.of("type", "object", "properties", Map.of());
        }
    }

    public void closeAll() {
        for (McpClient c : clients.values()) {
            try { c.close(); } catch (Exception ignore) { /* shutdown */ }
        }
        clients.clear();
    }

    // Keep imports referenced.
    @SuppressWarnings("unused")
    private Iterator<?> nothing() { return new ArrayList<>().iterator(); }
}
