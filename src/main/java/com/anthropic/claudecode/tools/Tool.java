package com.anthropic.claudecode.tools;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Map;

/**
 * A tool the model can invoke. Each tool declares its name, description, and a JSON Schema for inputs,
 * and implements execute() to produce a textual result.
 */
public interface Tool {

    /** Name as exposed to the model (must match what the model will emit). */
    String name();

    /** Human-readable description sent to the model. */
    String description();

    /** JSON Schema (as a Map matching the Anthropic tools format) for the input. */
    Map<String, Object> inputSchema();

    /**
     * Classification used by the agent runner to apply plan-mode policy.
     * Default is {@link ToolKind#MUTATING} — tools that are safe in plan mode must opt in.
     */
    default ToolKind kind() { return ToolKind.MUTATING; }

    /**
     * Execute the tool with model-supplied JSON input.
     * Should NEVER throw for tool-runtime errors — return ToolResult.error() instead.
     * Throwing is reserved for catastrophic failures (e.g., misuse by the agent loop).
     */
    ToolResult execute(JsonNode input, ToolContext ctx);

    /** Convert this tool into the JSON shape the Messages API expects under `tools`. */
    default Map<String, Object> toApiSchema() {
        return Map.of(
                "name", name(),
                "description", description(),
                "input_schema", inputSchema()
        );
    }
}
