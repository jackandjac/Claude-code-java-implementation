package com.anthropic.claudecode.tools;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Reads a file from the local filesystem. Returns content with `cat -n` style line numbering,
 * matching the original Claude Code Read tool. Supports offset/limit.
 */
public final class ReadTool implements Tool {

    private static final int DEFAULT_LIMIT = 2000;
    private static final int MAX_LINE_LEN = 2000;

    @Override
    public String name() { return "Read"; }

    @Override
    public ToolKind kind() { return ToolKind.READ_ONLY; }

    @Override
    public String description() {
        return """
               Reads a file from the local filesystem.

               Usage:
               - The file_path parameter must be an absolute path
               - Returns content in `cat -n` format (line numbers starting at 1)
               - Default limit: 2000 lines; long lines are truncated to 2000 chars
               - Use offset/limit for partial reads of large files
               """;
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "file_path", Map.of("type", "string", "description", "Absolute path to the file"),
                        "offset", Map.of("type", "integer", "description", "1-based line offset"),
                        "limit", Map.of("type", "integer", "description", "Maximum number of lines to read")
                ),
                "required", List.of("file_path")
        );
    }

    @Override
    public ToolResult execute(JsonNode input, ToolContext ctx) {
        String fp = input.path("file_path").asText("");
        if (fp.isBlank()) return ToolResult.error("file_path is required");
        Path p;
        try {
            p = Path.of(fp);
            if (!p.isAbsolute()) return ToolResult.error("file_path must be absolute: " + fp);
        } catch (Exception e) {
            return ToolResult.error("Invalid path: " + fp);
        }
        if (!Files.exists(p)) return ToolResult.error("File not found: " + fp);
        if (Files.isDirectory(p)) return ToolResult.error("Path is a directory, not a file: " + fp);

        int offset = input.path("offset").asInt(1);
        int limit = input.path("limit").asInt(DEFAULT_LIMIT);
        if (offset < 1) offset = 1;
        if (limit < 1) limit = DEFAULT_LIMIT;

        try {
            List<String> lines = Files.readAllLines(p);
            if (lines.isEmpty()) {
                ctx.markRead(p);
                return ToolResult.ok("<system-reminder>File exists but is empty.</system-reminder>");
            }
            int start = Math.min(offset - 1, lines.size());
            int end = Math.min(start + limit, lines.size());
            StringBuilder sb = new StringBuilder();
            for (int i = start; i < end; i++) {
                String line = lines.get(i);
                if (line.length() > MAX_LINE_LEN) line = line.substring(0, MAX_LINE_LEN) + "…[truncated]";
                sb.append(String.format("%6d\t%s%n", i + 1, line));
            }
            if (end < lines.size()) {
                sb.append(String.format("[file has %d more lines]%n", lines.size() - end));
            }
            ctx.markRead(p);
            return ToolResult.ok(sb.toString());
        } catch (IOException e) {
            return ToolResult.error("Read failed: " + e.getMessage());
        }
    }
}
