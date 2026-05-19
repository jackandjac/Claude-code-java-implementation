package com.anthropic.claudecode.tools;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Executes a shell command. Stdout and stderr are captured; output is bounded by
 * MAX_OUTPUT_BYTES to protect the model's context window.
 *
 * Note: This is the v1 minimal impl — no sandboxing, no AST-based command analysis,
 * no permission rules. The user-level safety layer is "user approves the CLI run".
 */
public final class BashTool implements Tool {

    private static final int MAX_OUTPUT_BYTES = 30_000;
    private static final long DEFAULT_TIMEOUT_MS = 120_000;
    private static final long MAX_TIMEOUT_MS = 600_000;

    @Override
    public String name() { return "Bash"; }

    @Override
    public String description() {
        return """
               Executes a shell command via /bin/sh -c (or cmd.exe on Windows) and returns combined stdout/stderr.

               Usage:
               - Working directory persists across calls (session cwd).
               - Default timeout 120s; max 600s via the `timeout` parameter (milliseconds).
               - Output is truncated past ~30KB.
               - Prefer Read/Grep tools over cat/grep for files.
               """;
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "command", Map.of("type", "string", "description", "The command to execute"),
                        "timeout", Map.of("type", "integer", "description", "Timeout in milliseconds (max 600000)"),
                        "description", Map.of("type", "string", "description", "Short description of what the command does")
                ),
                "required", List.of("command")
        );
    }

    @Override
    public ToolResult execute(JsonNode input, ToolContext ctx) {
        String cmd = input.path("command").asText("");
        if (cmd.isBlank()) return ToolResult.error("command is required");
        long timeout = Math.min(MAX_TIMEOUT_MS, Math.max(1000L, input.path("timeout").asLong(DEFAULT_TIMEOUT_MS)));

        ProcessBuilder pb = isWindows()
                ? new ProcessBuilder("cmd.exe", "/c", cmd)
                : new ProcessBuilder("/bin/sh", "-c", cmd);
        pb.directory(ctx.cwd().toFile());
        pb.redirectErrorStream(true);

        try {
            Process p = pb.start();
            StringBuilder out = new StringBuilder();
            boolean truncated;
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                truncated = drainBounded(r, out, MAX_OUTPUT_BYTES);
            }
            boolean done = p.waitFor(timeout, TimeUnit.MILLISECONDS);
            if (!done) {
                p.destroyForcibly();
                return ToolResult.error("Command timed out after " + timeout + " ms\n--- partial output ---\n" + out);
            }
            int exit = p.exitValue();
            String body = truncated ? out + "\n[output truncated to " + MAX_OUTPUT_BYTES + " bytes]" : out.toString();
            if (exit != 0) {
                return ToolResult.error("[exit " + exit + "]\n" + body);
            }
            return ToolResult.ok(body.isEmpty() ? "(no output)" : body);
        } catch (IOException e) {
            return ToolResult.error("Failed to start process: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return ToolResult.error("Interrupted");
        }
    }

    private static boolean drainBounded(BufferedReader r, StringBuilder out, int max) throws IOException {
        char[] buf = new char[4096];
        int n;
        while ((n = r.read(buf)) > 0) {
            if (out.length() + n > max) {
                out.append(buf, 0, max - out.length());
                // drain remainder to avoid blocking the process
                while (r.read(buf) > 0) { /* discard */ }
                return true;
            }
            out.append(buf, 0, n);
        }
        return false;
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }
}
