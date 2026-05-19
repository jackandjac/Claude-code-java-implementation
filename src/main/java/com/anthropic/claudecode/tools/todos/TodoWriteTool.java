package com.anthropic.claudecode.tools.todos;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolKind;
import com.anthropic.claudecode.tools.ToolResult;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Full-replace write of the todo list. The model passes a complete {@code todos} array;
 * we replace the in-memory list and echo a rendered view back.
 */
public final class TodoWriteTool implements Tool {

    private final TodoStore store;

    public TodoWriteTool(TodoStore store) { this.store = store; }

    @Override public String name() { return "TodoWrite"; }
    @Override public ToolKind kind() { return ToolKind.META; }

    @Override
    public String description() {
        return """
               Manages the session's todo list. Pass the COMPLETE list on every call; existing
               state is replaced. Each item must have: content (imperative), activeForm
               (present continuous), status (pending|in_progress|completed).
               Exactly one item should be in_progress at a time.
               """;
    }

    @Override
    public Map<String, Object> inputSchema() {
        Map<String, Object> item = Map.of(
                "type", "object",
                "properties", Map.of(
                        "content", Map.of("type", "string"),
                        "activeForm", Map.of("type", "string"),
                        "status", Map.of("type", "string", "enum",
                                List.of("pending", "in_progress", "completed"))
                ),
                "required", List.of("content", "activeForm", "status")
        );
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "todos", Map.of("type", "array", "items", item)
                ),
                "required", List.of("todos")
        );
    }

    @Override
    public ToolResult execute(JsonNode input, ToolContext ctx) {
        JsonNode arr = input.path("todos");
        if (!arr.isArray()) return ToolResult.error("todos must be an array");
        List<TodoItem> items = new ArrayList<>();
        int inProgress = 0;
        for (JsonNode n : arr) {
            String content = n.path("content").asText("");
            String active = n.path("activeForm").asText("");
            String status = n.path("status").asText("");
            if (content.isBlank() || active.isBlank() || status.isBlank()) {
                return ToolResult.error("Each todo requires content, activeForm, status");
            }
            TodoItem.Status s;
            try {
                s = TodoItem.Status.valueOf(status);
            } catch (IllegalArgumentException e) {
                return ToolResult.error("Invalid status: " + status);
            }
            if (s == TodoItem.Status.in_progress) inProgress++;
            items.add(new TodoItem(content, active, s));
        }
        if (inProgress > 1) {
            return ToolResult.error("At most one todo may be in_progress at a time (found " + inProgress + ")");
        }
        store.replace(items);
        return ToolResult.ok(store.render());
    }
}
