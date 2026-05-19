package com.anthropic.claudecode.tools.repl;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolKind;
import com.anthropic.claudecode.tools.ToolResult;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;

/**
 * Runs arbitrary Java in a persistent JShell session.
 *
 * <p>The original Claude Code REPL is a JS VM that exposes tools as functions. We use
 * JShell — JDK 21's bundled Java REPL — and keep the analogue: snippets persist across
 * calls, the model writes Java statements, the tool captures stdout and return values.
 *
 * <p>This is not sandboxed. The snippet runs in the host JVM and can do anything the
 * agent can. Use Bash if you only need a shell.
 *
 * <p><b>Footgun:</b> a snippet that calls {@code System.exit()} terminates the entire
 * agent process — including the CLI loop. JShell does not intercept this. Treat REPL
 * code with the same trust level as {@code Bash}: if you would not pipe it to
 * {@code /bin/sh}, do not pipe it to JShell.
 */
public final class ReplTool implements Tool {

    @Override public String name() { return "REPL"; }
    @Override public ToolKind kind() { return ToolKind.MUTATING; }

    @Override
    public String description() {
        return """
               Run Java code in a persistent JShell session.

               - State (variables, imports, methods) persists across REPL calls.
               - Returns stdout plus the evaluated value of each top-level expression.
               - Not sandboxed: same trust level as Bash.
               """;
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of("code", Map.of("type", "string")),
                "required", List.of("code")
        );
    }

    @Override
    public ToolResult execute(JsonNode input, ToolContext ctx) {
        ReplEngine engine = ctx.svc == null ? null : ctx.svc.replEngine();
        if (engine == null) return ToolResult.error("ReplEngine not configured");
        String code = input.path("code").asText("");
        if (code.isBlank()) return ToolResult.error("code is required");
        try {
            return ToolResult.ok(engine.eval(code));
        } catch (Exception e) {
            return ToolResult.error("REPL failed: " + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }
}
