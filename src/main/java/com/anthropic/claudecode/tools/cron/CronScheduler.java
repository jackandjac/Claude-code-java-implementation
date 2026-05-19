package com.anthropic.claudecode.tools.cron;

import com.anthropic.claudecode.agent.SubAgent;
import com.anthropic.claudecode.session.SessionServices;
import com.anthropic.claudecode.session.SessionState;
import com.anthropic.claudecode.tools.Tool;
import com.cronutils.model.Cron;
import com.cronutils.model.CronType;
import com.cronutils.model.definition.CronDefinitionBuilder;
import com.cronutils.model.time.ExecutionTime;
import com.cronutils.parser.CronParser;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * In-memory cron scheduler. Disabled by default; enable by setting
 * {@code CLAUDE_CODE_JAVA_ENABLE_CRON=1}. Jobs are LOST on CLI restart.
 *
 * <p>Uses the Quartz cron format (sec min hour dom month dow) via {@code cron-utils}.
 * Each tick fires a subagent with the entry's prompt.
 */
public final class CronScheduler {

    private final ScheduledExecutorService scheduler;
    private final CronParser parser = new CronParser(
            CronDefinitionBuilder.instanceDefinitionFor(CronType.QUARTZ));
    private final Map<String, CronEntry> entries = new LinkedHashMap<>();
    private final SessionServices svc;
    private final SessionState parentState;
    private final boolean enabled;

    public CronScheduler(SessionServices svc, SessionState parentState) {
        this.svc = svc;
        this.parentState = parentState;
        this.enabled = "1".equals(System.getenv("CLAUDE_CODE_JAVA_ENABLE_CRON"));
        this.scheduler = new ScheduledThreadPoolExecutor(1, r -> {
            Thread t = new Thread(r, "claude-cron");
            t.setDaemon(true);
            return t;
        });
    }

    public boolean enabled() { return enabled; }

    public synchronized Optional<CronEntry> get(String id) { return Optional.ofNullable(entries.get(id)); }
    public synchronized Collection<CronEntry> all() { return new LinkedHashMap<>(entries).values(); }

    public synchronized CronEntry schedule(String expression, String prompt,
                                           String systemPrompt, List<Tool> allowedTools) {
        if (!enabled) {
            throw new IllegalStateException("Cron disabled (set CLAUDE_CODE_JAVA_ENABLE_CRON=1 to enable)");
        }
        Cron cron = parser.parse(expression).validate();
        String id = "cron-" + UUID.randomUUID().toString().substring(0, 8);
        CronEntry e = new CronEntry(id, expression, prompt);
        entries.put(id, e);
        scheduleNext(e, cron, systemPrompt, allowedTools);
        return e;
    }

    private void scheduleNext(CronEntry e, Cron cron, String sys, List<Tool> tools) {
        if (e.cancelled) return;
        Optional<ZonedDateTime> next = ExecutionTime.forCron(cron).nextExecution(ZonedDateTime.now());
        if (next.isEmpty()) return;
        long delay = Math.max(1, Duration.between(Instant.now(), next.get().toInstant()).toMillis());
        e.future = scheduler.schedule(() -> {
            // Re-check on the executor thread: cancel() may have fired between
            // schedule() and the runnable starting. Without this, a cancelled cron would
            // run its subagent one more time AND re-arm itself for the next tick.
            if (e.cancelled) return;
            e.runCount++;
            e.lastRun = Instant.now();
            try {
                e.lastResult = SubAgent.run(svc, parentState, sys, tools, e.prompt, s -> {}, ev -> {});
                e.lastError = null;
            } catch (Exception ex) {
                e.lastError = ex.getClass().getSimpleName() + ": " + ex.getMessage();
            }
            scheduleNext(e, cron, sys, tools);
        }, delay, TimeUnit.MILLISECONDS);
    }

    public synchronized boolean cancel(String id) {
        CronEntry e = entries.remove(id);
        if (e == null) return false;
        e.cancelled = true;
        if (e.future != null) e.future.cancel(false);
        return true;
    }

    public Instant nextRun(String expression) {
        Cron c = parser.parse(expression).validate();
        return ExecutionTime.forCron(c).nextExecution(ZonedDateTime.now(ZoneId.systemDefault()))
                .map(ZonedDateTime::toInstant)
                .orElse(null);
    }
}
