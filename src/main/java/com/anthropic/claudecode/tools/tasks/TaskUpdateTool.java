package com.anthropic.claudecode.tools.tasks;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolKind;
import com.anthropic.claudecode.tools.ToolResult;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;

/** Updates a task's name/description (NOT its prompt — that would require a restart). */
public final class TaskUpdateTool implements Tool {

    @Override public String name() { return "TaskUpdate"; }
    @Override public ToolKind kind() { return ToolKind.META; }

    @Override
    public String description() {
        return "Update task metadata. The running prompt cannot be changed; use TaskStop + TaskCreate.";
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "id", Map.of("type", "string"),
                        "name", Map.of("type", "string"),
                        "description", Map.of("type", "string")
                ),
                "required", List.of("id")
        );
    }

    @Override
    public ToolResult execute(JsonNode input, ToolContext ctx) {
        TaskRegistry reg = ctx.svc == null ? null : ctx.svc.taskRegistry();
        if (reg == null) return ToolResult.error("TaskRegistry not configured");
        String id = input.path("id").asText("");
        if (id.isBlank()) return ToolResult.error("id is required");
        boolean ok = reg.update(id,
                input.path("name").asText(""),
                input.path("description").asText(""));
        return ok ? ToolResult.ok("Updated " + id) : ToolResult.error("No such task: " + id);
    }
}
