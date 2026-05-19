package com.anthropic.claudecode.tools.cron;

import com.anthropic.claudecode.agent.SystemPrompt;
import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolKind;
import com.anthropic.claudecode.tools.ToolRegistry;
import com.anthropic.claudecode.tools.ToolResult;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Schedules a recurring prompt. Disabled unless {@code CLAUDE_CODE_JAVA_ENABLE_CRON=1} is set.
 *
 * <p>The expression is Quartz-format: {@code sec min hour dom month dow}. Examples:
 * {@code 0 0/5 * * * ?} (every 5 minutes), {@code 0 0 9 ? * MON-FRI} (weekdays at 9am).
 */
public final class CronCreateTool implements Tool {

    @Override public String name() { return "CronCreate"; }
    @Override public ToolKind kind() { return ToolKind.MUTATING; }

    @Override
    public String description() {
        return """
               Schedule a recurring prompt. Requires CLAUDE_CODE_JAVA_ENABLE_CRON=1.

               - expression: Quartz cron expression (sec min hour dom mon dow)
               - prompt: the task to run on each tick
               - allowedTools: optional list of tool names

               WARNING: each tick runs a model call and spends API tokens.
               """;
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "expression", Map.of("type", "string"),
                        "prompt", Map.of("type", "string"),
                        "allowedTools", Map.of("type", "array", "items", Map.of("type", "string"))
                ),
                "required", List.of("expression", "prompt")
        );
    }

    @Override
    public ToolResult execute(JsonNode input, ToolContext ctx) {
        CronScheduler sched = ctx.svc == null ? null : ctx.svc.cronScheduler();
        if (sched == null) return ToolResult.error("CronScheduler not configured");
        if (!sched.enabled()) {
            return ToolResult.error("Cron disabled. Set CLAUDE_CODE_JAVA_ENABLE_CRON=1 and restart.");
        }
        String expression = input.path("expression").asText("");
        String prompt = input.path("prompt").asText("");
        if (expression.isBlank() || prompt.isBlank()) return ToolResult.error("expression and prompt are required");

        List<String> allow = new ArrayList<>();
        JsonNode a = input.path("allowedTools");
        if (a.isArray()) for (JsonNode n : a) allow.add(n.asText());

        ToolRegistry reg = ctx.svc.toolRegistry();
        if (reg == null) return ToolResult.error("ToolRegistry not configured");
        List<Tool> tools = new ArrayList<>();
        for (Tool t : reg.all()) {
            if (t.name().equals("Agent") || t.name().startsWith("Cron")) continue;
            if (allow.isEmpty() || allow.contains(t.name())) tools.add(t);
        }

        String sys = ctx.svc.systemPrompt() == null
                ? SystemPrompt.defaultPrompt(ctx.cwd().toString(), System.getProperty("os.name"))
                : ctx.svc.systemPrompt();

        try {
            CronEntry e = sched.schedule(expression, prompt, sys, tools);
            return ToolResult.ok("Cron created: " + e.id + "  expr=" + e.expression
                    + "  next=" + sched.nextRun(expression));
        } catch (Exception e) {
            return ToolResult.error("CronCreate failed: " + e.getMessage());
        }
    }
}
