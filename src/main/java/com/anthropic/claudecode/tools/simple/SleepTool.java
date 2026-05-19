package com.anthropic.claudecode.tools.simple;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolKind;
import com.anthropic.claudecode.tools.ToolResult;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;

/**
 * Pauses execution for a bounded duration. Capped at 60 seconds to avoid hanging the agent loop.
 */
public final class SleepTool implements Tool {

    private static final long MAX_MS = 60_000;

    @Override public String name() { return "Sleep"; }
    @Override public ToolKind kind() { return ToolKind.READ_ONLY; }

    @Override
    public String description() {
        return "Pauses the agent for a number of milliseconds (1..60000).";
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "ms", Map.of("type", "integer", "description", "Milliseconds to sleep (max 60000)")
                ),
                "required", List.of("ms")
        );
    }

    @Override
    public ToolResult execute(JsonNode input, ToolContext ctx) {
        long ms = input.path("ms").asLong(0);
        if (ms <= 0) return ToolResult.error("ms must be > 0");
        long clamped = Math.min(MAX_MS, ms);
        long start = System.currentTimeMillis();
        try {
            Thread.sleep(clamped);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return ToolResult.error("Interrupted after " + (System.currentTimeMillis() - start) + " ms");
        }
        return ToolResult.ok("Slept " + clamped + " ms" + (clamped < ms ? " (clamped from " + ms + ")" : ""));
    }
}
