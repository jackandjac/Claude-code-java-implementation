package com.anthropic.claudecode.api;

import java.util.List;
import java.util.Map;

/**
 * Request body for the Anthropic Messages API.
 * Messages and tools are plain JSON-serializable Maps for flexibility — they're built
 * by the agent loop and translated directly into the JSON body.
 */
public record MessageRequest(
        String model,
        int maxTokens,
        String system,
        List<Map<String, Object>> messages,
        List<Map<String, Object>> tools,
        Double temperature
) {
    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private String model;
        private int maxTokens = 4096;
        private String system;
        private List<Map<String, Object>> messages = List.of();
        private List<Map<String, Object>> tools = List.of();
        private Double temperature;

        public Builder model(String v) { this.model = v; return this; }
        public Builder maxTokens(int v) { this.maxTokens = v; return this; }
        public Builder system(String v) { this.system = v; return this; }
        public Builder messages(List<Map<String, Object>> v) { this.messages = v; return this; }
        public Builder tools(List<Map<String, Object>> v) { this.tools = v; return this; }
        public Builder temperature(Double v) { this.temperature = v; return this; }
        public MessageRequest build() {
            return new MessageRequest(model, maxTokens, system, messages, tools, temperature);
        }
    }
}
