package com.anthropic.claudecode.tools.tasks;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolKind;
import com.anthropic.claudecode.tools.ToolResult;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;

/** Returns a single task's status + result (if completed). */
public final class TaskGetTool implements Tool {

    @Override public String name() { return "TaskGet"; }
    @Override public ToolKind kind() { return ToolKind.READ_ONLY; }

    @Override
    public String description() { return "Get the status and (if done) the result of a task by id."; }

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
        return reg.get(id)
                .map(TaskGetTool::format)
                .map(ToolResult::ok)
                .orElseGet(() -> ToolResult.error("No such task: " + id));
    }

    private static String format(TaskRecord r) {
        StringBuilder sb = new StringBuilder();
        sb.append("id: ").append(r.id).append('\n');
        sb.append("name: ").append(r.name).append('\n');
        sb.append("status: ").append(r.status).append('\n');
        if (r.startedAt != null) sb.append("startedAt: ").append(r.startedAt).append('\n');
        if (r.finishedAt != null) sb.append("finishedAt: ").append(r.finishedAt).append('\n');
        if (r.error != null) sb.append("error: ").append(r.error).append('\n');
        if (r.result != null) sb.append("result:\n").append(r.result).append('\n');
        return sb.toString();
    }
}
