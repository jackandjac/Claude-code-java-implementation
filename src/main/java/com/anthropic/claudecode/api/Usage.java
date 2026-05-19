package com.anthropic.claudecode.api;

import com.fasterxml.jackson.databind.JsonNode;

public record Usage(int inputTokens, int outputTokens) {
    static Usage fromJson(JsonNode n) {
        return new Usage(
                n.path("input_tokens").asInt(0),
                n.path("output_tokens").asInt(0)
        );
    }
}
