package com.anthropic.claudecode.cli;

import com.anthropic.claudecode.session.UserInputProvider;
import org.jline.reader.LineReader;

/**
 * Wires the {@code UserInputProvider} contract used by AskUserQuestion to the JLine
 * line reader that powers the REPL. Reads one line synchronously from the user.
 */
public final class JLineUserInputProvider implements UserInputProvider {

    private final LineReader reader;

    public JLineUserInputProvider(LineReader reader) { this.reader = reader; }

    @Override
    public String ask(String prompt) {
        // Blank line keeps the question text on its own line above the input cursor.
        return reader.readLine("\n? " + prompt + "\n> ");
    }
}
