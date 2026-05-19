package com.anthropic.claudecode.tools;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Writes a file. If the file already exists, the model must have Read it first (enforced
 * by ToolContext) — preventing blind overwrites.
 */
public final class WriteTool implements Tool {

    @Override
    public String name() { return "Write"; }

    @Override
    public String description() {
        return """
               Writes a file to the local filesystem.

               Usage:
               - Overwrites the file if it exists. For existing files you MUST Read first.
               - file_path must be absolute.
               """;
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "file_path", Map.of("type", "string", "description", "Absolute path to the file"),
                        "content", Map.of("type", "string", "description", "Content to write")
                ),
                "required", List.of("file_path", "content")
        );
    }

    @Override
    public ToolResult execute(JsonNode input, ToolContext ctx) {
        String fp = input.path("file_path").asText("");
        if (fp.isBlank()) return ToolResult.error("file_path is required");
        if (!input.hasNonNull("content")) return ToolResult.error("content is required");
        String content = input.get("content").asText();

        Path p;
        try {
            p = Path.of(fp);
            if (!p.isAbsolute()) return ToolResult.error("file_path must be absolute: " + fp);
        } catch (Exception e) {
            return ToolResult.error("Invalid path: " + fp);
        }

        if (Files.exists(p)) {
            if (Files.isDirectory(p)) return ToolResult.error("Path is a directory: " + fp);
            if (!ctx.wasRead(p)) {
                return ToolResult.error("File exists but was not Read in this session. Read it first before overwriting.");
            }
        }

        try {
            if (p.getParent() != null) Files.createDirectories(p.getParent());
            Files.writeString(p, content, StandardCharsets.UTF_8);
            ctx.markRead(p); // writing implies we know its contents
            return ToolResult.ok("Wrote " + content.length() + " bytes to " + p);
        } catch (IOException e) {
            return ToolResult.error("Write failed: " + e.getMessage());
        }
    }
}
