package com.anthropic.claudecode.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Sealed hierarchy of content blocks the Messages API can produce or consume.
 * Currently: text and tool_use (model output), plus tool_result (user reply).
 */
public sealed interface ContentBlock permits ContentBlock.Text, ContentBlock.ToolUse {

    record Text(String text) implements ContentBlock {}

    record ToolUse(String id, String name, JsonNode input) implements ContentBlock {}

    static ContentBlock fromJson(JsonNode n) {
        String type = n.path("type").asText();
        return switch (type) {
            case "text" -> new Text(n.path("text").asText(""));
            case "tool_use" -> new ToolUse(
                    n.path("id").asText(),
                    n.path("name").asText(),
                    n.path("input")
            );
            default -> null;
        };
    }

    /**
     * Builder used by the streaming assembler to accumulate deltas.
     */
    final class Builder {
        private String type;
        private String text = "";
        private String toolId;
        private String toolName;
        private final StringBuilder partialJson = new StringBuilder();
        private JsonNode finalInput;

        void initFromStart(JsonNode cb) {
            this.type = cb.path("type").asText();
            if ("tool_use".equals(type)) {
                this.toolId = cb.path("id").asText();
                this.toolName = cb.path("name").asText();
                JsonNode inp = cb.get("input");
                // tool_use blocks start with empty {} input; deltas fill it
                if (inp != null && inp.isObject() && inp.size() > 0) this.finalInput = inp;
            } else if ("text".equals(type)) {
                this.text = cb.path("text").asText("");
            }
        }

        void applyDelta(JsonNode delta) {
            String dtype = delta.path("type").asText();
            switch (dtype) {
                case "text_delta" -> text += delta.path("text").asText("");
                case "input_json_delta" -> partialJson.append(delta.path("partial_json").asText(""));
                default -> { /* ignore signature_delta, thinking_delta, etc. */ }
            }
        }

        void finish() { /* nothing to do; resolved in toBlock */ }

        ContentBlock toBlock(ObjectMapper mapper) {
            if ("tool_use".equals(type)) {
                JsonNode input = finalInput;
                if (input == null) {
                    String json = partialJson.length() == 0 ? "{}" : partialJson.toString();
                    try {
                        input = mapper.readTree(json);
                    } catch (Exception e) {
                        input = mapper.createObjectNode();
                    }
                }
                return new ToolUse(toolId, toolName, input);
            }
            return new Text(text);
        }
    }
}
