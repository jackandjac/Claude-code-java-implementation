package com.anthropic.claudecode.tools.team;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolKind;
import com.anthropic.claudecode.tools.ToolResult;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Registers a new team template used by the Agent tool to spawn specialized subagents. */
public final class TeamCreateTool implements Tool {

    private final TeamRegistry registry;
    public TeamCreateTool(TeamRegistry registry) { this.registry = registry; }

    @Override public String name() { return "TeamCreate"; }
    @Override public ToolKind kind() { return ToolKind.META; }

    @Override
    public String description() {
        return "Register a subagent template (team) by name. Fields: name, description, "
                + "promptAddendum (added to system prompt), allowedTools (list of tool names).";
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "name", Map.of("type", "string"),
                        "description", Map.of("type", "string"),
                        "promptAddendum", Map.of("type", "string"),
                        "allowedTools", Map.of("type", "array", "items", Map.of("type", "string"))
                ),
                "required", List.of("name", "description")
        );
    }

    @Override
    public ToolResult execute(JsonNode input, ToolContext ctx) {
        String name = input.path("name").asText("");
        if (name.isBlank()) return ToolResult.error("name is required");
        String desc = input.path("description").asText("");
        if (desc.isBlank()) return ToolResult.error("description is required");
        String addendum = input.path("promptAddendum").asText("");
        List<String> allowed = new ArrayList<>();
        JsonNode tools = input.path("allowedTools");
        if (tools.isArray()) for (JsonNode t : tools) allowed.add(t.asText());

        registry.put(new Team(name, desc, addendum, List.copyOf(allowed)));
        return ToolResult.ok("Team registered: " + name + " (allowedTools=" + allowed + ")");
    }
}
