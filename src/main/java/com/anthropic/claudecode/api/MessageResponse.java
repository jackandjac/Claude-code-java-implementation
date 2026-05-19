package com.anthropic.claudecode.api;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;

/**
 * Response from the Anthropic Messages API.
 */
public record MessageResponse(
        String id,
        String role,
        String model,
        List<ContentBlock> content,
        String stopReason,
        Usage usage
) {
    public boolean hasToolUse() {
        if (content == null) return false;
        for (ContentBlock b : content) {
            if (b instanceof ContentBlock.ToolUse) return true;
        }
        return false;
    }

    public String textConcatenated() {
        StringBuilder sb = new StringBuilder();
        if (content != null) {
            for (ContentBlock b : content) {
                if (b instanceof ContentBlock.Text t) sb.append(t.text());
            }
        }
        return sb.toString();
    }

    static MessageResponse fromJson(JsonNode root) {
        String id = root.path("id").asText(null);
        String role = root.path("role").asText("assistant");
        String model = root.path("model").asText(null);
        String stopReason = root.path("stop_reason").asText(null);
        List<ContentBlock> blocks = new ArrayList<>();
        JsonNode arr = root.path("content");
        if (arr.isArray()) {
            for (JsonNode n : arr) {
                ContentBlock cb = ContentBlock.fromJson(n);
                if (cb != null) blocks.add(cb);
            }
        }
        Usage usage = root.has("usage") ? Usage.fromJson(root.get("usage")) : null;
        return new MessageResponse(id, role, model, blocks, stopReason, usage);
    }
}
