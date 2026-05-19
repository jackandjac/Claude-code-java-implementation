package com.anthropic.claudecode.session;

import com.anthropic.claudecode.agent.AppMode;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Per-session mutable state. Each subagent gets its own SessionState (forked from its parent).
 *
 * <p>Tracks: cwd, files already Read (for the Read-before-Edit policy), current mode,
 * and the current agent depth (parent = 0).
 */
public final class SessionState {

    private final Path cwd;
    private final Set<String> readFiles = new HashSet<>();
    private volatile AppMode mode = AppMode.NORMAL;
    private final AtomicInteger agentDepth = new AtomicInteger(0);

    public SessionState(Path cwd) {
        this.cwd = cwd.toAbsolutePath().normalize();
    }

    public Path cwd() { return cwd; }
    public AppMode mode() { return mode; }
    public void setMode(AppMode m) { this.mode = m; }
    public int agentDepth() { return agentDepth.get(); }

    public void markRead(Path absolute) {
        readFiles.add(absolute.toAbsolutePath().normalize().toString());
    }

    public boolean wasRead(Path absolute) {
        return readFiles.contains(absolute.toAbsolutePath().normalize().toString());
    }

    /**
     * Forks a child state for a subagent. The child inherits cwd and mode but starts with
     * an empty readFiles set (subagents see no parent context) and depth+1.
     */
    public SessionState forkChild() {
        SessionState child = new SessionState(this.cwd);
        child.mode = this.mode;
        child.agentDepth.set(this.agentDepth.get() + 1);
        return child;
    }
}
