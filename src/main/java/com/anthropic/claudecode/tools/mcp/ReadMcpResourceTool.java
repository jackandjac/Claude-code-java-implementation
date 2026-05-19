package com.anthropic.claudecode.tools.mcp;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolKind;
import com.anthropic.claudecode.tools.ToolResult;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * Reads one resource from an MCP server by URI.
 *
 * <p>For text resources, returns {@code text} verbatim. For blob resources, returns the
 * base64 string prefixed with a {@code [base64]} marker so the caller knows it must be
 * decoded.
 */
public final class ReadMcpResourceTool implements Tool {

    @Override public String name() { return "ReadMcpResourceTool"; }
    @Override public ToolKind kind() { return ToolKind.READ_ONLY; }

    @Override
    public String description() {
        return "Read one MCP resource by server name and uri.";
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "server", Map.of("type", "string"),
                        "uri", Map.of("type", "string")
                ),
                "required", List.of("server", "uri")
        );
    }

    @Override
    public ToolResult execute(JsonNode input, ToolContext ctx) {
        McpManager mgr = ctx.svc == null ? null : ctx.svc.mcpManager();
        if (mgr == null) return ToolResult.error("McpManager not configured");
        String server = input.path("server").asText("");
        String uri = input.path("uri").asText("");
        if (server.isBlank() || uri.isBlank()) return ToolResult.error("server and uri are required");

        McpClient c = mgr.client(server);
        if (c == null) return ToolResult.error("Unknown MCP server: " + server);

        try {
            JsonNode result = c.readResource(uri);
            return ToolResult.ok(renderContents(result.path("contents")));
        } catch (IOException e) {
            return ToolResult.error("Failed to read " + uri + ": " + e.getMessage());
        }
    }

    private String renderContents(JsonNode contents) {
        if (!contents.isArray() || contents.size() == 0) return "(empty resource)";
        StringBuilder sb = new StringBuilder();
        for (JsonNode part : contents) {
            if (part.has("text")) {
                if (!sb.isEmpty()) sb.append("\n---\n");
                sb.append(part.path("text").asText(""));
            } else if (part.has("blob")) {
                if (!sb.isEmpty()) sb.append("\n---\n");
                sb.append("[base64] ").append(part.path("blob").asText(""));
            }
        }
        return sb.length() == 0 ? contents.toString() : sb.toString();
    }
}
