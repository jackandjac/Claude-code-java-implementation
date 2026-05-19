package com.anthropic.claudecode.tools.tasks;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolKind;
import com.anthropic.claudecode.tools.ToolResult;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.Map;

/** Lists all tasks in this session with their status. */
public final class TaskListTool implements Tool {

    @Override public String name() { return "TaskList"; }
    @Override public ToolKind kind() { return ToolKind.READ_ONLY; }

    @Override public String description() { return "List all tasks (id, name, status)."; }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of("type", "object", "properties", Map.of());
    }

    @Override
    public ToolResult execute(JsonNode input, ToolContext ctx) {
        TaskRegistry reg = ctx.svc == null ? null : ctx.svc.taskRegistry();
        if (reg == null) return ToolResult.error("TaskRegistry not configured");
        StringBuilder sb = new StringBuilder();
        for (TaskRecord r : reg.all()) {
            sb.append(r.id).append('\t').append(r.status).append('\t').append(r.name).append('\n');
        }
        return sb.length() == 0 ? ToolResult.ok("(no tasks)") : ToolResult.ok(sb.toString());
    }
}
