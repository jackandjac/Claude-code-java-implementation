package com.anthropic.claudecode.tools.todos;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * In-memory todo list with full-replace semantics.
 *
 * <p>The original TodoWriteTool takes a full {@code todos[]} array on each call and replaces the
 * list — we preserve that contract. Readers see an immutable snapshot.
 */
public final class TodoStore {

    private List<TodoItem> todos = List.of();

    public synchronized void replace(List<TodoItem> next) {
        todos = List.copyOf(next);
    }

    public synchronized List<TodoItem> snapshot() {
        return Collections.unmodifiableList(new ArrayList<>(todos));
    }

    /** Renders a human-readable summary like `[✓ done] [▶ doing] [ ] todo`. */
    public synchronized String render() {
        if (todos.isEmpty()) return "(no todos)";
        StringBuilder sb = new StringBuilder();
        for (TodoItem t : todos) {
            String mark = switch (t.status()) {
                case completed -> "✓";
                case in_progress -> "▶";
                case pending -> " ";
            };
            String label = t.status() == TodoItem.Status.in_progress ? t.activeForm() : t.content();
            sb.append("[").append(mark).append("] ").append(label).append('\n');
        }
        return sb.toString();
    }
}
