package com.anthropic.claudecode.tools.send;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolKind;
import com.anthropic.claudecode.tools.ToolResult;
import com.anthropic.claudecode.tools.tasks.TaskRegistry;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;

/**
 * Enqueues a message for a running task. v2 limitation: the task does not currently poll its
 * inbox mid-execution. The queued message is preserved on the task record and exposed via
 * TaskGet/TaskOutput — useful for human-readable correspondence but NOT for live injection into
 * the subagent's conversation. Returns ok with that caveat in the message.
 */
public final class SendMessageTool implements Tool {

    @Override public String name() { return "SendMessage"; }
    @Override public ToolKind kind() { return ToolKind.MUTATING; }

    @Override
    public String description() {
        return "Enqueue a message for a task. Note: in v2 the queued message is NOT injected "
                + "into the running subagent's conversation; it's recorded on the task for "
                + "the user / a follow-up call to inspect.";
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "to", Map.of("type", "string", "description", "task id"),
                        "message", Map.of("type", "string")
                ),
                "required", List.of("to", "message")
        );
    }

    @Override
    public ToolResult execute(JsonNode input, ToolContext ctx) {
        TaskRegistry reg = ctx.svc == null ? null : ctx.svc.taskRegistry();
        if (reg == null) return ToolResult.error("TaskRegistry not configured");
        String to = input.path("to").asText("");
        String msg = input.path("message").asText("");
        if (to.isBlank() || msg.isBlank()) return ToolResult.error("to and message are required");
        boolean ok = reg.enqueueMessage(to, msg);
        return ok ? ToolResult.ok("Enqueued for " + to + " (note: not live-injected; v2 limitation)")
                : ToolResult.error("No such task: " + to);
    }
}
