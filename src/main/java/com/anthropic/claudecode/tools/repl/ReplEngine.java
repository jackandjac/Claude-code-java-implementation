package com.anthropic.claudecode.tools.repl;

import jdk.jshell.JShell;
import jdk.jshell.Snippet;
import jdk.jshell.SnippetEvent;
import jdk.jshell.SourceCodeAnalysis;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Long-lived JShell engine used by {@link ReplTool}.
 *
 * <p>Snippets persist across calls, so the model can build state across REPL turns.
 * stdout is captured per-call and concatenated with each snippet's evaluation value.
 *
 * <p>This is not sandboxed — JShell shares the host JVM. Treat REPL calls as full
 * code execution, exactly like a Bash tool call.
 */
public final class ReplEngine implements AutoCloseable {

    private final JShell shell;
    private final ByteArrayOutputStream stdoutCapture = new ByteArrayOutputStream();
    private final PrintStream capturePrintStream;

    public ReplEngine() {
        this.capturePrintStream = new PrintStream(stdoutCapture, true, StandardCharsets.UTF_8);
        this.shell = JShell.builder().out(capturePrintStream).err(capturePrintStream).build();
    }

    /** Evaluates one chunk of Java source. Returns rendered stdout + values + diagnostics. */
    public synchronized String eval(String source) {
        stdoutCapture.reset();
        StringBuilder out = new StringBuilder();

        SourceCodeAnalysis sca = shell.sourceCodeAnalysis();
        String remaining = source;
        while (!remaining.isBlank()) {
            SourceCodeAnalysis.CompletionInfo info = sca.analyzeCompletion(remaining);
            String unit = info.source();
            if (unit == null || unit.isBlank()) break;
            evalUnit(unit, out);
            remaining = info.remaining() == null ? "" : info.remaining();
        }

        capturePrintStream.flush();
        String captured = stdoutCapture.toString(StandardCharsets.UTF_8);
        if (!captured.isEmpty()) {
            out.append("[stdout]\n").append(captured);
        }
        return out.length() == 0 ? "(no output)" : out.toString();
    }

    private void evalUnit(String unit, StringBuilder out) {
        List<SnippetEvent> events = shell.eval(unit);
        for (SnippetEvent ev : events) {
            if (ev.causeSnippet() != null) continue; // skip dependents
            Snippet snippet = ev.snippet();
            if (ev.exception() != null) {
                out.append("[exception] ").append(ev.exception().getClass().getSimpleName())
                   .append(": ").append(ev.exception().getMessage()).append('\n');
            } else if (ev.status() == Snippet.Status.REJECTED) {
                shell.diagnostics(snippet).forEach(d ->
                        out.append("[error] ").append(d.getMessage(null)).append('\n'));
            } else if (ev.value() != null && !ev.value().isEmpty()) {
                out.append("=> ").append(ev.value()).append('\n');
            }
        }
    }

    @Override
    public synchronized void close() {
        shell.close();
    }
}
