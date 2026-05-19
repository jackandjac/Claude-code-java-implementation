package com.anthropic.claudecode.tools.tasks;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolKind;
import com.anthropic.claudecode.tools.ToolResult;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;

/** Returns the captured partial output of a task. */
public final class TaskOutputTool implements Tool {

    @Override public String name() { return "TaskOutput"; }
    @Override public ToolKind kind() { return ToolKind.READ_ONLY; }

    @Override public String description() { return "Get the partial output captured from a task so far."; }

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
        return reg.get(id).map(r -> {
            StringBuilder sb = new StringBuilder();
            for (String c : r.outputChunks) sb.append(c);
            return ToolResult.ok(sb.length() == 0 ? "(no output yet)" : sb.toString());
        }).orElseGet(() -> ToolResult.error("No such task: " + id));
    }
}
