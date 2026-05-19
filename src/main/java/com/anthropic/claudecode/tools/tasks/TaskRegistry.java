package com.anthropic.claudecode.tools.tasks;

import com.anthropic.claudecode.agent.SubAgent;
import com.anthropic.claudecode.session.SessionServices;
import com.anthropic.claudecode.session.SessionState;
import com.anthropic.claudecode.tools.Tool;

import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Registry of background tasks. Each task wraps a {@link SubAgent#run} invocation submitted to
 * the session's background executor.
 *
 * <p>Tasks are isolated from the parent's conversation; they receive only the prompt and the
 * configured tool list. Status transitions: pending → running → (completed | failed | stopped).
 */
public final class TaskRegistry {

    private final Map<String, TaskRecord> tasks = new LinkedHashMap<>();
    private final SessionServices svc;
    private final SessionState parentState;

    public TaskRegistry(SessionServices svc, SessionState parentState) {
        this.svc = svc;
        this.parentState = parentState;
    }

    public synchronized TaskRecord create(String name, String description, String prompt,
                                          String systemPrompt, List<Tool> allowedTools) {
        String id = "task-" + UUID.randomUUID().toString().substring(0, 8);
        TaskRecord rec = new TaskRecord(id, name, description, prompt);
        tasks.put(id, rec);

        rec.future = svc.backgroundExecutor.submit(() -> {
            rec.status = TaskRecord.Status.running;
            rec.startedAt = Instant.now();
            try {
                String result = SubAgent.run(
                        svc, parentState, systemPrompt, allowedTools, prompt,
                        rec::appendOutput,
                        ev -> {
                            if (ev instanceof com.anthropic.claudecode.agent.Agent.ToolEvent.Finished f) {
                                rec.appendOutput("[tool:" + f.name() + " "
                                        + (f.result().isError() ? "✗" : "✓") + "]");
                            }
                        });
                rec.result = result;
                rec.status = TaskRecord.Status.completed;
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                rec.status = TaskRecord.Status.stopped;
                rec.error = "Interrupted";
            } catch (Exception e) {
                rec.status = TaskRecord.Status.failed;
                rec.error = e.getClass().getSimpleName() + ": " + e.getMessage();
            } finally {
                rec.finishedAt = Instant.now();
            }
        });
        return rec;
    }

    public synchronized Optional<TaskRecord> get(String id) {
        return Optional.ofNullable(tasks.get(id));
    }

    public synchronized Collection<TaskRecord> all() {
        return new LinkedHashMap<>(tasks).values();
    }

    public synchronized boolean stop(String id) {
        TaskRecord r = tasks.get(id);
        if (r == null) return false;
        if (r.future != null) r.future.cancel(true);
        if (r.status == TaskRecord.Status.pending || r.status == TaskRecord.Status.running) {
            r.status = TaskRecord.Status.stopped;
            r.finishedAt = Instant.now();
        }
        return true;
    }

    public synchronized boolean update(String id, String name, String description) {
        TaskRecord r = tasks.get(id);
        if (r == null) return false;
        if (name != null && !name.isBlank()) r.name = name;
        if (description != null && !description.isBlank()) r.description = description;
        return true;
    }

    public synchronized boolean enqueueMessage(String id, String message) {
        TaskRecord r = tasks.get(id);
        if (r == null) return false;
        r.pendingMessages.add(message);
        return true;
    }
}
