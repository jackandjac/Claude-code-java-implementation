package com.anthropic.claudecode.tools.mcp;

import java.util.List;
import java.util.Map;

/**
 * Configuration for a single MCP server.
 *
 * <p>Two transports are supported in v2:
 * <ul>
 *   <li>{@code stdio} — spawn a subprocess and exchange JSON-RPC over its stdin/stdout
 *       (one JSON object per line). Requires {@link #command} (and optional {@link #args}/{@link #env}).</li>
 *   <li>{@code sse} — connect to an HTTP endpoint that returns Server-Sent Events.
 *       Requests are POSTed back to the same URL. Requires {@link #url} (and optional {@link #headers}).</li>
 * </ul>
 */
public record McpServerConfig(
        String name,
        String type,
        String command,
        List<String> args,
        Map<String, String> env,
        String url,
        Map<String, String> headers
) {
    public static McpServerConfig stdio(String name, String command, List<String> args, Map<String, String> env) {
        return new McpServerConfig(name, "stdio", command,
                args == null ? List.of() : List.copyOf(args),
                env == null ? Map.of() : Map.copyOf(env),
                null, Map.of());
    }

    public static McpServerConfig sse(String name, String url, Map<String, String> headers) {
        return new McpServerConfig(name, "sse", null, List.of(), Map.of(), url,
                headers == null ? Map.of() : Map.copyOf(headers));
    }
}
