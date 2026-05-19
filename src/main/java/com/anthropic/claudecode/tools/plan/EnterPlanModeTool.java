package com.anthropic.claudecode.tools.plan;

import com.anthropic.claudecode.agent.AppMode;
import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolKind;
import com.anthropic.claudecode.tools.ToolResult;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.Map;

/**
 * Switches the session into PLAN mode. While in PLAN mode the agent runner refuses MUTATING
 * tools; only READ_ONLY (Read, Grep, Glob, …) and META (ExitPlanMode, ToolSearch, …) run.
 */
public final class EnterPlanModeTool implements Tool {

    @Override public String name() { return "EnterPlanMode"; }
    @Override public ToolKind kind() { return ToolKind.META; }

    @Override
    public String description() {
        return "Enter PLAN mode. Read/search tools remain available; file mutations and shell "
                + "execution are blocked. Use this when the user asks you to research or design.";
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of("type", "object", "properties", Map.of());
    }

    @Override
    public ToolResult execute(JsonNode input, ToolContext ctx) {
        if (ctx.mode() == AppMode.PLAN) return ToolResult.ok("Already in PLAN mode.");
        ctx.state.setMode(AppMode.PLAN);
        return ToolResult.ok("Entered PLAN mode. Mutating tools are disabled until ExitPlanMode is called.");
    }
}
