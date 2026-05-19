package com.anthropic.claudecode.tools.plan;

import com.anthropic.claudecode.agent.AppMode;
import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolKind;
import com.anthropic.claudecode.tools.ToolResult;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.Map;

/**
 * Exits PLAN mode and returns to NORMAL operation. Optionally takes a {@code plan} string
 * which is echoed back; this lets the model present a final plan as part of the exit call.
 */
public final class ExitPlanModeTool implements Tool {

    @Override public String name() { return "ExitPlanMode"; }
    @Override public ToolKind kind() { return ToolKind.META; }

    @Override
    public String description() {
        return "Exit PLAN mode and return to NORMAL. Pass the final plan as the `plan` parameter "
                + "for user confirmation.";
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "plan", Map.of("type", "string", "description", "The plan to present")
                )
        );
    }

    @Override
    public ToolResult execute(JsonNode input, ToolContext ctx) {
        if (ctx.mode() != AppMode.PLAN) return ToolResult.ok("Not in PLAN mode; no-op.");
        ctx.state.setMode(AppMode.NORMAL);
        String plan = input.path("plan").asText("");
        if (plan.isBlank()) return ToolResult.ok("Exited PLAN mode.");
        return ToolResult.ok("Exited PLAN mode. Plan:\n" + plan);
    }
}
