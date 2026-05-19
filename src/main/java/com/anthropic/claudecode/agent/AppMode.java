package com.anthropic.claudecode.agent;

/**
 * The agent's current operating mode.
 *
 * <p>{@link #NORMAL}: all tools available.
 * <p>{@link #PLAN}: only READ_ONLY and META tools may run. The agent is expected to analyze
 *   and present a plan; the user must explicitly exit plan mode before mutations.
 */
public enum AppMode { NORMAL, PLAN }
