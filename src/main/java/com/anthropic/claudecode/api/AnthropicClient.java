package com.anthropic.claudecode.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.function.Consumer;

/**
 * Minimal Anthropic Messages API client with SSE streaming support.
 * No SDK dependency — direct HTTPS calls.
 */
public class AnthropicClient {

    private static final String DEFAULT_BASE_URL = "https://api.anthropic.com";
    private static final String ANTHROPIC_VERSION = "2023-06-01";

    private final String apiKey;
    private final String baseUrl;
    private final String model;
    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient http;

    public AnthropicClient(String apiKey, String model) {
        this(apiKey, model, DEFAULT_BASE_URL);
    }

    public AnthropicClient(String apiKey, String model, String baseUrl) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalArgumentException("ANTHROPIC_API_KEY is required");
        }
        this.apiKey = apiKey;
        this.model = model;
        this.baseUrl = baseUrl;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(30))
                .version(HttpClient.Version.HTTP_2)
                .build();
    }

    /**
     * Send a non-streaming Messages API request.
     */
    public MessageResponse createMessage(MessageRequest req) throws Exception {
        ObjectNode body = buildBody(req, false);
        HttpRequest httpReq = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/v1/messages"))
                .header("x-api-key", apiKey)
                .header("anthropic-version", ANTHROPIC_VERSION)
                .header("content-type", "application/json")
                .timeout(Duration.ofMinutes(5))
                .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body), StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> resp = http.send(httpReq, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() / 100 != 2) {
            throw new RuntimeException("Anthropic API error " + resp.statusCode() + ": " + resp.body());
        }
        JsonNode root = mapper.readTree(resp.body());
        return MessageResponse.fromJson(root);
    }

    /**
     * Streaming variant. Calls onEvent for each SSE event with the parsed JSON node.
     * Returns the final assembled MessageResponse after message_stop.
     */
    public MessageResponse streamMessage(MessageRequest req, Consumer<StreamEvent> onEvent) throws Exception {
        ObjectNode body = buildBody(req, true);
        HttpRequest httpReq = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/v1/messages"))
                .header("x-api-key", apiKey)
                .header("anthropic-version", ANTHROPIC_VERSION)
                .header("content-type", "application/json")
                .header("accept", "text/event-stream")
                .timeout(Duration.ofMinutes(10))
                .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body), StandardCharsets.UTF_8))
                .build();

        HttpResponse<java.io.InputStream> resp = http.send(httpReq, HttpResponse.BodyHandlers.ofInputStream());
        if (resp.statusCode() / 100 != 2) {
            String err = new String(resp.body().readAllBytes(), StandardCharsets.UTF_8);
            throw new RuntimeException("Anthropic API error " + resp.statusCode() + ": " + err);
        }

        StreamAssembler assembler = new StreamAssembler(mapper);
        try (BufferedReader r = new BufferedReader(new InputStreamReader(resp.body(), StandardCharsets.UTF_8))) {
            String eventName = null;
            StringBuilder dataBuf = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) {
                if (line.isEmpty()) {
                    if (eventName != null && dataBuf.length() > 0) {
                        JsonNode data = mapper.readTree(dataBuf.toString());
                        StreamEvent evt = new StreamEvent(eventName, data);
                        assembler.apply(evt);
                        onEvent.accept(evt);
                    }
                    eventName = null;
                    dataBuf.setLength(0);
                } else if (line.startsWith("event:")) {
                    eventName = line.substring(6).trim();
                } else if (line.startsWith("data:")) {
                    if (dataBuf.length() > 0) dataBuf.append('\n');
                    dataBuf.append(line.substring(5).trim());
                }
                // ignore other lines (id:, retry:, comments starting with :)
            }
        }
        return assembler.build();
    }

    private ObjectNode buildBody(MessageRequest req, boolean stream) {
        ObjectNode body = mapper.createObjectNode();
        body.put("model", req.model() != null ? req.model() : model);
        body.put("max_tokens", req.maxTokens());
        if (req.system() != null && !req.system().isBlank()) {
            body.put("system", req.system());
        }
        body.set("messages", mapper.valueToTree(req.messages()));
        if (req.tools() != null && !req.tools().isEmpty()) {
            body.set("tools", mapper.valueToTree(req.tools()));
        }
        if (stream) body.put("stream", true);
        if (req.temperature() != null) body.put("temperature", req.temperature());
        return body;
    }

    public String model() {
        return model;
    }

    public record StreamEvent(String name, JsonNode data) {}

    /**
     * Reassembles streamed content_block_delta events into a final MessageResponse,
     * matching the shape of the non-streaming endpoint.
     */
    private static final class StreamAssembler {
        private final ObjectMapper mapper;
        private String id;
        private String role = "assistant";
        private String model;
        private String stopReason;
        private final java.util.List<ContentBlock.Builder> blocks = new java.util.ArrayList<>();
        private Usage usage;

        StreamAssembler(ObjectMapper mapper) { this.mapper = mapper; }

        void apply(StreamEvent evt) {
            switch (evt.name()) {
                case "message_start" -> {
                    JsonNode m = evt.data().get("message");
                    if (m != null) {
                        if (m.hasNonNull("id")) id = m.get("id").asText();
                        if (m.hasNonNull("model")) model = m.get("model").asText();
                        if (m.hasNonNull("role")) role = m.get("role").asText();
                    }
                }
                case "content_block_start" -> {
                    int idx = evt.data().get("index").asInt();
                    JsonNode cb = evt.data().get("content_block");
                    while (blocks.size() <= idx) blocks.add(new ContentBlock.Builder());
                    blocks.get(idx).initFromStart(cb);
                }
                case "content_block_delta" -> {
                    int idx = evt.data().get("index").asInt();
                    JsonNode delta = evt.data().get("delta");
                    blocks.get(idx).applyDelta(delta);
                }
                case "content_block_stop" -> {
                    int idx = evt.data().get("index").asInt();
                    blocks.get(idx).finish();
                }
                case "message_delta" -> {
                    JsonNode d = evt.data().get("delta");
                    if (d != null && d.hasNonNull("stop_reason")) stopReason = d.get("stop_reason").asText();
                    JsonNode u = evt.data().get("usage");
                    if (u != null) usage = Usage.fromJson(u);
                }
                case "message_stop" -> { /* terminal */ }
                default -> { /* ping, error, others ignored */ }
            }
        }

        MessageResponse build() {
            List<ContentBlock> out = new java.util.ArrayList<>();
            for (ContentBlock.Builder b : blocks) out.add(b.toBlock(mapper));
            return new MessageResponse(id, role, model, out, stopReason, usage);
        }
    }
}
