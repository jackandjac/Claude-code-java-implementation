package com.anthropic.claudecode.tools.mcp;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolKind;
import com.anthropic.claudecode.tools.ToolResult;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Wraps one tool from an MCP server as a {@link Tool} the local agent can dispatch.
 *
 * <p>Names follow the original convention: {@code mcp__<server>__<tool>}. Periods, slashes,
 * and other non-identifier characters in either part are replaced with underscores so the
 * model can address the tool reliably.
 */
public final class McpToolAdapter implements Tool {

    private final McpClient client;
    private final String remoteName;
    private final String localName;
    private final String description;
    private final Map<String, Object> inputSchema;

    public McpToolAdapter(McpClient client, String remoteName, String description,
                          Map<String, Object> inputSchema) {
        this.client = client;
        this.remoteName = remoteName;
        this.localName = "mcp__" + normalize(client.serverName()) + "__" + normalize(remoteName);
        this.description = description == null ? "(no description)" : description;
        this.inputSchema = inputSchema == null ? defaultSchema() : inputSchema;
    }

    @Override public String name() { return localName; }
    @Override public String description() { return description; }
    @Override public ToolKind kind() { return ToolKind.MUTATING; }
    @Override public Map<String, Object> inputSchema() { return inputSchema; }

    @Override
    public ToolResult execute(JsonNode input, ToolContext ctx) {
        try {
            JsonNode result = client.callTool(remoteName, input);
            JsonNode content = result.path("content");
            if (result.path("isError").asBoolean(false)) {
                return ToolResult.error(stringifyContent(content));
            }
            return ToolResult.ok(stringifyContent(content));
        } catch (IOException e) {
            return ToolResult.error("MCP call failed: " + e.getMessage());
        }
    }

    private String stringifyContent(JsonNode content) {
        if (content == null || content.isMissingNode() || content.isNull()) return "";
        if (content.isArray()) {
            StringBuilder sb = new StringBuilder();
            for (JsonNode part : content) {
                if (part.path("type").asText().equals("text")) {
                    if (!sb.isEmpty()) sb.append('\n');
                    sb.append(part.path("text").asText(""));
                }
            }
            return sb.length() == 0 ? content.toString() : sb.toString();
        }
        return content.toString();
    }

    private static Map<String, Object> defaultSchema() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "object");
        m.put("properties", Map.of());
        return m;
    }

    private static String normalize(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (char c : s.toCharArray()) {
            sb.append(Character.isLetterOrDigit(c) || c == '_' ? c : '_');
        }
        return sb.toString();
    }
}
