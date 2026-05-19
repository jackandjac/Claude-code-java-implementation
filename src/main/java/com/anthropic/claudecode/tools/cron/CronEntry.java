package com.anthropic.claudecode.tools.cron;

import java.time.Instant;
import java.util.concurrent.ScheduledFuture;

/**
 * Mutable record for a cron-scheduled prompt. Each tick the scheduler invokes the prompt
 * through a fresh subagent and stores the result.
 */
public final class CronEntry {
    public final String id;
    public final String expression;
    public final String prompt;
    public volatile Instant lastRun;
    public volatile String lastResult;
    public volatile String lastError;
    public volatile int runCount;
    public volatile ScheduledFuture<?> future;
    /** Set by {@link CronScheduler#cancel} so an in-flight tick stops re-arming itself. */
    public volatile boolean cancelled;

    public CronEntry(String id, String expression, String prompt) {
        this.id = id;
        this.expression = expression;
        this.prompt = prompt;
    }
}
