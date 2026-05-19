package com.anthropic.claudecode.agent;

import com.anthropic.claudecode.api.AnthropicClient;
import com.anthropic.claudecode.api.ContentBlock;
import com.anthropic.claudecode.api.MessageRequest;
import com.anthropic.claudecode.api.MessageResponse;
import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolKind;
import com.anthropic.claudecode.tools.ToolRegistry;
import com.anthropic.claudecode.tools.ToolResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Tool-use agent loop. Holds conversation state, sends a turn to the Anthropic API,
 * executes any tool_use blocks returned, and continues until the model produces a text-only
 * response (no tool_use blocks).
 *
 * <p>v2 changes: dispatches via a {@link ToolRegistry} (so dynamically-registered tools like
 * MCP show up), enforces {@link AppMode#PLAN} by refusing {@link ToolKind#MUTATING} tools
 * without calling the model, and accepts a pluggable {@link ToolContext}.
 */
public final class Agent {

    /** Hard cap on tool-use iterations per user turn — guards against runaway loops. */
    private static final int MAX_ITERATIONS = 50;

    private final AnthropicClient client;
    private final ToolRegistry registry;
    private final ToolContext ctx;
    private final String systemPrompt;
    private final ObjectMapper mapper = new ObjectMapper();
    private final List<Map<String, Object>> history = new ArrayList<>();

    public Agent(AnthropicClient client, ToolRegistry registry, ToolContext ctx, String systemPrompt) {
        this.client = client;
        this.registry = registry;
        this.ctx = ctx;
        this.systemPrompt = systemPrompt;
    }

    /**
     * Process one user message and return the model's final assistant text.
     * Streams text deltas through onStreamText; tool activity through onToolEvent.
     */
    public String sendUserMessage(String userText,
                                  Consumer<String> onStreamText,
                                  Consumer<ToolEvent> onToolEvent) throws Exception {
        history.add(Map.of(
                "role", "user",
                "content", List.of(Map.of("type", "text", "text", userText))
        ));

        for (int iter = 0; iter < MAX_ITERATIONS; iter++) {
            List<Map<String, Object>> toolSchemas = new ArrayList<>();
            for (Tool t : registry.all()) toolSchemas.add(t.toApiSchema());

            MessageRequest req = MessageRequest.builder()
                    .system(systemPrompt)
                    .maxTokens(4096)
                    .messages(new ArrayList<>(history))
                    .tools(toolSchemas)
                    .build();

            MessageResponse resp = client.streamMessage(req, evt -> {
                if ("content_block_delta".equals(evt.name())) {
                    JsonNode delta = evt.data().path("delta");
                    if ("text_delta".equals(delta.path("type").asText())) {
                        onStreamText.accept(delta.path("text").asText(""));
                    }
                }
            });

            // Append assistant turn to history.
            List<Map<String, Object>> assistantContent = new ArrayList<>();
            for (ContentBlock b : resp.content()) {
                if (b instanceof ContentBlock.Text t) {
                    if (!t.text().isEmpty()) assistantContent.add(Map.of("type", "text", "text", t.text()));
                } else if (b instanceof ContentBlock.ToolUse tu) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("type", "tool_use");
                    m.put("id", tu.id());
                    m.put("name", tu.name());
                    m.put("input", mapper.convertValue(tu.input(), Object.class));
                    assistantContent.add(m);
                }
            }
            history.add(Map.of("role", "assistant", "content", assistantContent));

            if (!resp.hasToolUse()) {
                return resp.textConcatenated();
            }

            // Execute every tool_use block and reply with tool_results in one user turn.
            List<Map<String, Object>> toolResults = new ArrayList<>();
            for (ContentBlock b : resp.content()) {
                if (!(b instanceof ContentBlock.ToolUse tu)) continue;
                Tool tool = registry.get(tu.name()).orElse(null);
                ToolResult tr;
                if (tool == null) {
                    tr = ToolResult.error("Unknown tool: " + tu.name());
                } else if (ctx.mode() == AppMode.PLAN && tool.kind() == ToolKind.MUTATING) {
                    tr = ToolResult.error("Tool '" + tu.name() + "' is not available in PLAN mode. "
                            + "Use ExitPlanMode first, or use a READ_ONLY tool.");
                } else {
                    onToolEvent.accept(new ToolEvent.Started(tu.name(), tu.input()));
                    try {
                        tr = tool.execute(tu.input(), ctx);
                    } catch (Exception ex) {
                        tr = ToolResult.error("Tool threw: " + ex.getClass().getSimpleName() + ": " + ex.getMessage());
                    }
                    onToolEvent.accept(new ToolEvent.Finished(tu.name(), tr));
                }
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("type", "tool_result");
                result.put("tool_use_id", tu.id());
                result.put("content", tr.content());
                if (tr.isError()) result.put("is_error", true);
                toolResults.add(result);
            }
            history.add(Map.of("role", "user", "content", toolResults));
        }
        return "[stopped: hit max tool-use iterations (" + MAX_ITERATIONS + ")]";
    }

    public void resetConversation() { history.clear(); }

    public sealed interface ToolEvent {
        record Started(String name, JsonNode input) implements ToolEvent {}
        record Finished(String name, ToolResult result) implements ToolEvent {}
    }
}
