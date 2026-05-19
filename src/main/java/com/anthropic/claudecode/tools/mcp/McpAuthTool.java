package com.anthropic.claudecode.tools.mcp;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolKind;
import com.anthropic.claudecode.tools.ToolResult;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;

/**
 * Reports the auth status of MCP servers.
 *
 * <p>v2 limitation: claude-code-java does not perform OAuth handshakes automatically.
 * If a server requires OAuth, configure the {@code Authorization} header in the
 * {@code headers} block of {@code .mcp.json} with a token obtained out-of-band.
 *
 * <p>This tool's purpose is to surface which servers failed to connect and why,
 * so the model can tell the user to fix their config.
 */
public final class McpAuthTool implements Tool {

    @Override public String name() { return "McpAuthTool"; }
    @Override public ToolKind kind() { return ToolKind.READ_ONLY; }

    @Override
    public String description() {
        return """
               Report MCP server connection / auth status.

               v2 does not run an OAuth flow; supply tokens via the `headers` field in
               .mcp.json. This tool lists which servers connected and which failed.
               """;
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of("type", "object", "properties", Map.of(), "required", List.of());
    }

    @Override
    public ToolResult execute(JsonNode input, ToolContext ctx) {
        McpManager mgr = ctx.svc == null ? null : ctx.svc.mcpManager();
        if (mgr == null) return ToolResult.error("McpManager not configured");

        StringBuilder sb = new StringBuilder();
        sb.append("Connected:\n");
        if (mgr.clients().isEmpty()) {
            sb.append("  (none)\n");
        } else {
            for (McpClient c : mgr.clients()) {
                sb.append("  - ").append(c.serverName()).append('\n');
            }
        }
        sb.append("\nFailed:\n");
        Map<String, String> fails = mgr.failures();
        if (fails.isEmpty()) {
            sb.append("  (none)\n");
        } else {
            fails.forEach((k, v) -> sb.append("  - ").append(k).append(": ").append(v).append('\n'));
        }
        return ToolResult.ok(sb.toString());
    }
}
