package com.anthropic.claudecode.tools.ask;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolKind;
import com.anthropic.claudecode.tools.ToolResult;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;

/**
 * Prompts the user for input via the REPL and returns their answer to the model.
 *
 * <p>Restrictions (per design): only allowed at the top-level agent (depth 0). Subagents calling
 * this would reentrantly access the REPL's LineReader, which is unsafe. We return an explicit
 * error in that case rather than hanging.
 */
public final class AskUserQuestionTool implements Tool {

    @Override public String name() { return "AskUserQuestion"; }
    @Override public ToolKind kind() { return ToolKind.META; }

    @Override
    public String description() {
        return "Asks the user a question and returns their typed answer. ONLY available at the "
                + "top-level agent; subagents will receive an error.";
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "question", Map.of("type", "string", "description", "The question to display")
                ),
                "required", List.of("question")
        );
    }

    @Override
    public ToolResult execute(JsonNode input, ToolContext ctx) {
        if (ctx.agentDepth() > 0) {
            return ToolResult.error("AskUserQuestion is not available inside subagents (depth=" + ctx.agentDepth() + ")");
        }
        String q = input.path("question").asText("");
        if (q.isBlank()) return ToolResult.error("question is required");
        if (ctx.svc == null || ctx.svc.userInput == null) {
            return ToolResult.error("No interactive user input provider configured");
        }
        try {
            String answer = ctx.svc.userInput.ask(q);
            return ToolResult.ok(answer == null ? "(no answer)" : answer);
        } catch (UnsupportedOperationException e) {
            return ToolResult.error(e.getMessage());
        }
    }
}
