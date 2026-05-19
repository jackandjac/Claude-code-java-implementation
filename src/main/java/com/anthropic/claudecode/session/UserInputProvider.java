package com.anthropic.claudecode.session;

/**
 * Bridge for tools that need synchronous user input (e.g. AskUserQuestion).
 * In interactive mode this is wired to the REPL's line reader; in one-shot mode it throws.
 */
public interface UserInputProvider {

    /** Returns the user's answer to a question, or throws if no interactive user is available. */
    String ask(String prompt) throws UnsupportedOperationException;

    /** Always-throwing implementation used in one-shot mode. */
    UserInputProvider NONE = prompt -> {
        throw new UnsupportedOperationException("AskUserQuestion requires an interactive REPL session");
    };
}
