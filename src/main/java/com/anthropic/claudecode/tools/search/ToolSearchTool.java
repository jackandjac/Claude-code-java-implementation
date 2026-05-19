package com.anthropic.claudecode.tools.search;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolKind;
import com.anthropic.claudecode.tools.ToolRegistry;
import com.anthropic.claudecode.tools.ToolResult;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Lists available tools, optionally filtered. Two query forms:
 * <ul>
 *   <li>{@code select:Name1,Name2} — return only these tools (exact names).</li>
 *   <li>any other text — keyword substring search across name and description.</li>
 * </ul>
 */
public final class ToolSearchTool implements Tool {

    private final ToolRegistry registry;

    public ToolSearchTool(ToolRegistry registry) { this.registry = registry; }

    @Override public String name() { return "ToolSearch"; }
    @Override public ToolKind kind() { return ToolKind.META; }

    @Override
    public String description() {
        return """
               Search the tool registry. Useful when you need to discover what's available.

               Query forms:
               - "select:Name1,Name2" — return only the named tools
               - any keyword — substring match against name + description
               """;
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "query", Map.of("type", "string", "description", "Search query or select:Names"),
                        "max_results", Map.of("type", "integer", "description", "Result cap (default 10)")
                ),
                "required", List.of("query")
        );
    }

    @Override
    public ToolResult execute(JsonNode input, ToolContext ctx) {
        String q = input.path("query").asText("").trim();
        if (q.isEmpty()) return ToolResult.error("query is required");
        int max = input.path("max_results").asInt(10);
        if (max <= 0) max = 10;

        List<Tool> hits;
        if (q.startsWith("select:")) {
            List<String> names = Arrays.stream(q.substring(7).split(","))
                    .map(String::trim).filter(s -> !s.isEmpty()).toList();
            hits = names.stream().map(n -> registry.get(n).orElse(null)).filter(t -> t != null).toList();
        } else {
            String lc = q.toLowerCase(Locale.ROOT);
            hits = registry.all().stream()
                    .filter(t -> t.name().toLowerCase(Locale.ROOT).contains(lc)
                            || t.description().toLowerCase(Locale.ROOT).contains(lc))
                    .limit(max)
                    .toList();
        }

        if (hits.isEmpty()) return ToolResult.ok("No tools match.");
        StringBuilder sb = new StringBuilder();
        for (Tool t : hits) {
            String firstLine = t.description().lines().findFirst().orElse("");
            sb.append("- ").append(t.name()).append(" — ").append(firstLine).append('\n');
        }
        return ToolResult.ok(sb.toString());
    }
}
