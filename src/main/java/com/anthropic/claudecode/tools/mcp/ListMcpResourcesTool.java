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
 * Lists resources from one or all connected MCP servers.
 *
 * <p>Output format: one line per resource as {@code <server>\t<uri>\t<name>\t<description>}.
 * Servers that report no resources (or that error) emit a single line noting the situation.
 */
public final class ListMcpResourcesTool implements Tool {

    @Override public String name() { return "ListMcpResourcesTool"; }
    @Override public ToolKind kind() { return ToolKind.READ_ONLY; }

    @Override
    public String description() {
        return "List MCP resources from connected servers. Optional `server` filter.";
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of("server", Map.of("type", "string")),
                "required", List.of()
        );
    }

    @Override
    public ToolResult execute(JsonNode input, ToolContext ctx) {
        McpManager mgr = ctx.svc == null ? null : ctx.svc.mcpManager();
        if (mgr == null) return ToolResult.error("McpManager not configured");

        String filter = input.path("server").asText("").trim();
        StringBuilder sb = new StringBuilder();
        for (McpClient c : mgr.clients()) {
            if (!filter.isEmpty() && !filter.equals(c.serverName())) continue;
            appendServerResources(sb, c);
        }
        return sb.length() == 0
                ? ToolResult.ok("(no MCP resources" + (filter.isEmpty() ? "" : " for server " + filter) + ")")
                : ToolResult.ok(sb.toString());
    }

    private void appendServerResources(StringBuilder sb, McpClient c) {
        try {
            JsonNode result = c.listResources();
            JsonNode arr = result.path("resources");
            if (!arr.isArray() || arr.size() == 0) {
                sb.append(c.serverName()).append("\t(no resources)\n");
                return;
            }
            for (JsonNode r : arr) {
                sb.append(c.serverName()).append('\t')
                  .append(r.path("uri").asText("")).append('\t')
                  .append(r.path("name").asText("")).append('\t')
                  .append(r.path("description").asText("")).append('\n');
            }
        } catch (IOException e) {
            sb.append(c.serverName()).append("\t(error: ").append(e.getMessage()).append(")\n");
        }
    }
}
