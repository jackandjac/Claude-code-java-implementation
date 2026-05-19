package com.anthropic.claudecode.tools.cron;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolKind;
import com.anthropic.claudecode.tools.ToolResult;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;

/** Cancels and removes a cron entry. */
public final class CronDeleteTool implements Tool {

    @Override public String name() { return "CronDelete"; }
    @Override public ToolKind kind() { return ToolKind.MUTATING; }

    @Override public String description() { return "Delete a cron entry by id."; }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of("id", Map.of("type", "string")),
                "required", List.of("id")
        );
    }

    @Override
    public ToolResult execute(JsonNode input, ToolContext ctx) {
        CronScheduler sched = ctx.svc == null ? null : ctx.svc.cronScheduler();
        if (sched == null) return ToolResult.error("CronScheduler not configured");
        String id = input.path("id").asText("");
        if (id.isBlank()) return ToolResult.error("id is required");
        return sched.cancel(id) ? ToolResult.ok("Cancelled " + id) : ToolResult.error("No such cron: " + id);
    }
}
