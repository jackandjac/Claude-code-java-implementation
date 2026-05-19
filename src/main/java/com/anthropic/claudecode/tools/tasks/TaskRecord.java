package com.anthropic.claudecode.tools.tasks;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.Future;

/**
 * Mutable record of a background task. Created by {@link TaskRegistry#create}, transitioned by
 * the executor thread and observed by polling tools (TaskGet, TaskList, TaskOutput).
 */
public final class TaskRecord {

    public enum Status { pending, running, completed, failed, stopped }

    public final String id;
    public volatile String name;
    public volatile String description;
    public final String prompt;
    public final Instant createdAt = Instant.now();
    public volatile Instant startedAt;
    public volatile Instant finishedAt;
    public volatile Status status = Status.pending;
    public volatile String result;
    public volatile String error;

    /** Partial output snapshots streamed during execution (capped to MAX_OUTPUT_CHUNKS). */
    public final List<String> outputChunks = new ArrayList<>();
    public static final int MAX_OUTPUT_CHUNKS = 200;

    /** Pending messages queued via SendMessage; consumed on the next continuation (not implemented in v2 directly). */
    public final Deque<String> pendingMessages = new ArrayDeque<>();

    /** Set after submission. Used by TaskStop to cancel. */
    public volatile Future<?> future;

    public TaskRecord(String id, String name, String description, String prompt) {
        this.id = id;
        this.name = name;
        this.description = description;
        this.prompt = prompt;
    }

    public synchronized void appendOutput(String chunk) {
        if (outputChunks.size() >= MAX_OUTPUT_CHUNKS) outputChunks.remove(0);
        outputChunks.add(chunk);
    }
}
