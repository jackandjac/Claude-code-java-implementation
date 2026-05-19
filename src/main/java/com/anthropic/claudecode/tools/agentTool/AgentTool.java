package com.anthropic.claudecode.tools.agentTool;

import com.anthropic.claudecode.agent.SubAgent;
import com.anthropic.claudecode.agent.SystemPrompt;
import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolKind;
import com.anthropic.claudecode.tools.ToolRegistry;
import com.anthropic.claudecode.tools.ToolResult;
import com.anthropic.claudecode.tools.team.Team;
import com.anthropic.claudecode.tools.team.TeamRegistry;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Spawns a synchronous subagent to handle a focused task. Blocks until the subagent returns its
 * final assistant message. If a {@code team} name is provided, the corresponding {@link Team}'s
 * tool allowlist and prompt addendum apply; otherwise the subagent inherits the parent's tools
 * (minus AgentTool itself, to limit nesting).
 */
public final class AgentTool implements Tool {

    @Override public String name() { return "Agent"; }
    @Override public ToolKind kind() { return ToolKind.META; }

    @Override
    public String description() {
        return """
               Spawn a synchronous subagent to handle a focused, well-scoped task.

               Usage:
               - prompt: required — the task description (be specific and self-contained)
               - team: optional — name of a registered team template
               - subagent_type: optional — "general-purpose" (default)

               Subagents run with depth limit 2; they do not see the parent's conversation.
               Returns the subagent's final response as text.
               """;
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "prompt", Map.of("type", "string"),
                        "team", Map.of("type", "string"),
                        "subagent_type", Map.of("type", "string")
                ),
                "required", List.of("prompt")
        );
    }

    @Override
    public ToolResult execute(JsonNode input, ToolContext ctx) {
        String prompt = input.path("prompt").asText("");
        if (prompt.isBlank()) return ToolResult.error("prompt is required");
        if (ctx.svc == null) return ToolResult.error("SessionServices not configured");
        if (ctx.svc.toolRegistry() == null) return ToolResult.error("ToolRegistry not configured");

        TeamRegistry teamReg = ctx.svc.teamRegistry();
        Team team = null;
        String teamName = input.path("team").asText("");
        if (!teamName.isBlank() && teamReg != null) {
            team = teamReg.get(teamName).orElse(null);
            if (team == null) return ToolResult.error("Unknown team: " + teamName);
        }

        ToolRegistry parentReg = ctx.svc.toolRegistry();
        List<Tool> childTools = new ArrayList<>();
        List<String> allow = team == null ? null : team.allowedTools();
        for (Tool t : parentReg.all()) {
            if (t.name().equals(name())) continue;  // never expose Agent to itself
            if (allow == null || allow.isEmpty() || allow.contains(t.name())) childTools.add(t);
        }

        String baseSys = ctx.svc.systemPrompt();
        if (baseSys == null || baseSys.isBlank()) {
            baseSys = SystemPrompt.defaultPrompt(ctx.cwd().toString(), System.getProperty("os.name"));
        }
        String childSys = team == null || team.promptAddendum() == null || team.promptAddendum().isBlank()
                ? baseSys
                : baseSys + "\n\n--- Team: " + team.name() + " ---\n" + team.promptAddendum();

        try {
            String result = SubAgent.run(
                    ctx.svc, ctx.state, childSys, childTools, prompt,
                    s -> {}, e -> {}
            );
            return ToolResult.ok(result == null ? "(no output)" : result);
        } catch (Exception e) {
            return ToolResult.error("Subagent failed: " + e.getMessage());
        }
    }
}
