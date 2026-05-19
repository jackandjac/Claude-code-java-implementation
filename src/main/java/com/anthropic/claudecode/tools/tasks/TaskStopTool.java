package com.anthropic.claudecode.tools.tasks;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolKind;
import com.anthropic.claudecode.tools.ToolResult;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;

/** Stops a running task. */
public final class TaskStopTool implements Tool {

    @Override public String name() { return "TaskStop"; }
    @Override public ToolKind kind() { return ToolKind.MUTATING; }

    @Override public String description() { return "Stop (cancel) a running task by id."; }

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
        TaskRegistry reg = ctx.svc == null ? null : ctx.svc.taskRegistry();
        if (reg == null) return ToolResult.error("TaskRegistry not configured");
        String id = input.path("id").asText("");
        if (id.isBlank()) return ToolResult.error("id is required");
        boolean ok = reg.stop(id);
        return ok ? ToolResult.ok("Stopped " + id) : ToolResult.error("No such task: " + id);
    }
}
