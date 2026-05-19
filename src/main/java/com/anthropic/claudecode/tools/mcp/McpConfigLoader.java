package com.anthropic.claudecode.tools.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Loads MCP server configs from disk.
 *
 * <p>Sources in order (later overrides earlier on name collision):
 * <ol>
 *   <li>{@code ~/.claude-code-java/mcp.json}</li>
 *   <li>{@code <cwd>/.mcp.json}</li>
 * </ol>
 *
 * <p>File format (matches the MCP convention used by claude-code):
 * <pre>
 * {
 *   "mcpServers": {
 *     "github": { "type": "stdio", "command": "node", "args": ["server.js"], "env": {"X": "1"} },
 *     "remote":  { "type": "sse",   "url": "https://example.com/mcp", "headers": {"Authorization": "Bearer..."} }
 *   }
 * }
 * </pre>
 */
public final class McpConfigLoader {

    private final ObjectMapper json;

    public McpConfigLoader(ObjectMapper json) { this.json = json; }

    public List<McpServerConfig> load(Path cwd) {
        Map<String, McpServerConfig> merged = new HashMap<>();
        Path home = Path.of(System.getProperty("user.home"), ".claude-code-java", "mcp.json");
        Path proj = cwd.resolve(".mcp.json");
        for (Path p : List.of(home, proj)) {
            for (McpServerConfig c : tryLoad(p)) merged.put(c.name(), c);
        }
        return new ArrayList<>(merged.values());
    }

    private List<McpServerConfig> tryLoad(Path file) {
        if (!Files.isRegularFile(file)) return List.of();
        try {
            JsonNode root = json.readTree(Files.readString(file));
            JsonNode servers = root.path("mcpServers");
            if (!servers.isObject()) return List.of();
            List<McpServerConfig> out = new ArrayList<>();
            for (Iterator<Map.Entry<String, JsonNode>> it = servers.fields(); it.hasNext(); ) {
                Map.Entry<String, JsonNode> e = it.next();
                McpServerConfig cfg = parseServer(e.getKey(), e.getValue());
                if (cfg != null) out.add(cfg);
            }
            return out;
        } catch (IOException ignore) {
            return List.of();
        }
    }

    private McpServerConfig parseServer(String name, JsonNode node) {
        String type = node.path("type").asText("stdio");
        return switch (type) {
            case "stdio" -> {
                String command = node.path("command").asText("");
                if (command.isEmpty()) yield null;
                List<String> args = new ArrayList<>();
                if (node.path("args").isArray()) for (JsonNode a : node.get("args")) args.add(a.asText());
                Map<String, String> env = new HashMap<>();
                if (node.path("env").isObject()) {
                    for (Iterator<Map.Entry<String, JsonNode>> it = node.get("env").fields(); it.hasNext(); ) {
                        Map.Entry<String, JsonNode> e = it.next();
                        env.put(e.getKey(), e.getValue().asText(""));
                    }
                }
                yield McpServerConfig.stdio(name, command, args, env);
            }
            case "sse", "http" -> {
                String url = node.path("url").asText("");
                if (url.isEmpty()) yield null;
                Map<String, String> headers = new HashMap<>();
                if (node.path("headers").isObject()) {
                    for (Iterator<Map.Entry<String, JsonNode>> it = node.get("headers").fields(); it.hasNext(); ) {
                        Map.Entry<String, JsonNode> e = it.next();
                        headers.put(e.getKey(), e.getValue().asText(""));
                    }
                }
                yield McpServerConfig.sse(name, url, headers);
            }
            default -> null;
        };
    }
}
