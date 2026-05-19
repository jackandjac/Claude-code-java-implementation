package com.anthropic.claudecode.tools.simple;

import com.anthropic.claudecode.api.MessageRequest;
import com.anthropic.claudecode.api.MessageResponse;
import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolKind;
import com.anthropic.claudecode.tools.ToolResult;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;

/**
 * Asks the model to produce a short summary of caller-supplied text. The summary is constrained
 * to a single paragraph; we deliberately do NOT pass the agent's full conversation history,
 * to keep the cost predictable.
 */
public final class BriefTool implements Tool {

    @Override public String name() { return "Brief"; }
    @Override public ToolKind kind() { return ToolKind.READ_ONLY; }

    @Override
    public String description() {
        return "Summarize the given text in one paragraph. Requires a `text` parameter; do not "
                + "use this to summarize the conversation — pass the exact content you want summarized.";
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "text", Map.of("type", "string", "description", "Text to summarize")
                ),
                "required", List.of("text")
        );
    }

    @Override
    public ToolResult execute(JsonNode input, ToolContext ctx) {
        String text = input.path("text").asText("");
        if (text.isBlank()) return ToolResult.error("text is required");
        if (ctx.svc == null || ctx.svc.client == null) return ToolResult.error("no Anthropic client configured");

        MessageRequest req = MessageRequest.builder()
                .maxTokens(512)
                .system("You produce one-paragraph summaries. No preamble.")
                .messages(List.of(Map.of(
                        "role", "user",
                        "content", List.of(Map.of("type", "text", "text",
                                "Summarize in one paragraph:\n\n" + text))
                )))
                .build();

        try {
            MessageResponse resp = ctx.svc.client.createMessage(req);
            return ToolResult.ok(resp.textConcatenated().trim());
        } catch (Exception e) {
            return ToolResult.error("Brief failed: " + e.getMessage());
        }
    }
}
