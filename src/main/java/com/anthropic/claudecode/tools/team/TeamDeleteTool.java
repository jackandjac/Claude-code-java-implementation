package com.anthropic.claudecode.tools.team;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolKind;
import com.anthropic.claudecode.tools.ToolResult;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;

/** Removes a team template. */
public final class TeamDeleteTool implements Tool {

    private final TeamRegistry registry;
    public TeamDeleteTool(TeamRegistry registry) { this.registry = registry; }

    @Override public String name() { return "TeamDelete"; }
    @Override public ToolKind kind() { return ToolKind.META; }

    @Override
    public String description() { return "Delete a team by name."; }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of("name", Map.of("type", "string")),
                "required", List.of("name")
        );
    }

    @Override
    public ToolResult execute(JsonNode input, ToolContext ctx) {
        String name = input.path("name").asText("");
        if (name.isBlank()) return ToolResult.error("name is required");
        if (!registry.remove(name)) return ToolResult.error("No such team: " + name);
        return ToolResult.ok("Team removed: " + name);
    }
}
