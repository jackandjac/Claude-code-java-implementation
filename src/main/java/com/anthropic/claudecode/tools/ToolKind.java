package com.anthropic.claudecode.tools;

/**
 * Classification used by the agent runner to enforce plan-mode constraints.
 *
 * <ul>
 *   <li>{@link #READ_ONLY} — never mutates filesystem, process state, or the network. Safe in plan mode.</li>
 *   <li>{@link #MUTATING} — produces side effects (writes files, runs commands, mutates registries).
 *       Denied in plan mode.</li>
 *   <li>{@link #META} — operates on the agent itself (mode switches, tool discovery, asking the user).
 *       Allowed regardless of mode.</li>
 * </ul>
 */
public enum ToolKind {
    READ_ONLY,
    MUTATING,
    META
}
