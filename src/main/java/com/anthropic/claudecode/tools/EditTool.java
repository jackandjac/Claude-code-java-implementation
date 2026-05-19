package com.anthropic.claudecode.tools;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Exact string replacement in a file. Mirrors the Claude Code Edit tool semantics:
 *   - old_string must occur exactly once unless replace_all=true
 *   - file must have been Read first
 */
public final class EditTool implements Tool {

    @Override
    public String name() { return "Edit"; }

    @Override
    public String description() {
        return """
               Performs exact string replacements in files.

               Usage:
               - You must Read the file at least once in this session before editing.
               - old_string must match exactly (including whitespace) and be unique unless replace_all=true.
               - Use the smallest unique old_string that identifies the target.
               """;
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "file_path", Map.of("type", "string", "description", "Absolute path"),
                        "old_string", Map.of("type", "string", "description", "Exact text to replace"),
                        "new_string", Map.of("type", "string", "description", "Replacement text"),
                        "replace_all", Map.of("type", "boolean", "description", "Replace every occurrence")
                ),
                "required", List.of("file_path", "old_string", "new_string")
        );
    }

    @Override
    public ToolResult execute(JsonNode input, ToolContext ctx) {
        String fp = input.path("file_path").asText("");
        String oldS = input.path("old_string").asText("");
        String newS = input.path("new_string").asText("");
        boolean replaceAll = input.path("replace_all").asBoolean(false);

        if (fp.isBlank()) return ToolResult.error("file_path is required");
        if (oldS.isEmpty()) return ToolResult.error("old_string must be non-empty");
        if (oldS.equals(newS)) return ToolResult.error("old_string and new_string are identical — no edit needed");

        Path p;
        try {
            p = Path.of(fp);
            if (!p.isAbsolute()) return ToolResult.error("file_path must be absolute: " + fp);
        } catch (Exception e) {
            return ToolResult.error("Invalid path: " + fp);
        }
        if (!Files.exists(p)) return ToolResult.error("File not found: " + fp);
        if (!ctx.wasRead(p)) {
            return ToolResult.error("File was not Read in this session. Read it first before editing.");
        }

        try {
            String content = Files.readString(p, StandardCharsets.UTF_8);
            int count = countOccurrences(content, oldS);
            if (count == 0) return ToolResult.error("old_string not found in file");
            if (count > 1 && !replaceAll) {
                return ToolResult.error("old_string occurs " + count + " times — make it unique or set replace_all=true");
            }
            String updated = replaceAll ? content.replace(oldS, newS) : replaceFirst(content, oldS, newS);
            Files.writeString(p, updated, StandardCharsets.UTF_8);
            return ToolResult.ok("Replaced " + (replaceAll ? count + " occurrence(s)" : "1 occurrence") + " in " + p);
        } catch (IOException e) {
            return ToolResult.error("Edit failed: " + e.getMessage());
        }
    }

    private static int countOccurrences(String hay, String needle) {
        if (needle.isEmpty()) return 0;
        int count = 0, i = 0;
        while ((i = hay.indexOf(needle, i)) != -1) { count++; i += needle.length(); }
        return count;
    }

    private static String replaceFirst(String hay, String needle, String repl) {
        int i = hay.indexOf(needle);
        return hay.substring(0, i) + repl + hay.substring(i + needle.length());
    }
}
