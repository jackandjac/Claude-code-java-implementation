package com.anthropic.claudecode.tools;

import com.anthropic.claudecode.agent.AppMode;
import com.anthropic.claudecode.session.SessionServices;
import com.anthropic.claudecode.session.SessionState;

import java.nio.file.Path;

/**
 * Façade passed to every tool. Delegates to {@link SessionServices} (immutable wiring) and
 * {@link SessionState} (mutable per-session state).
 *
 * <p>The v1 surface ({@link #cwd()}, {@link #markRead}, {@link #wasRead}) is preserved so
 * the original 5 file tools work unchanged. Newer tools reach into {@link #svc} for richer
 * services.
 */
public final class ToolContext {

    public final SessionServices svc;
    public final SessionState state;

    public ToolContext(SessionServices svc, SessionState state) {
        this.svc = svc;
        this.state = state;
    }

    /** Back-compat: construct a minimal context with only cwd (used by tests). */
    public ToolContext(Path cwd) {
        this.svc = null;
        this.state = new SessionState(cwd);
    }

    public Path cwd() { return state.cwd(); }
    public AppMode mode() { return state.mode(); }
    public int agentDepth() { return state.agentDepth(); }
    public void markRead(Path absolute) { state.markRead(absolute); }
    public boolean wasRead(Path absolute) { return state.wasRead(absolute); }
}
