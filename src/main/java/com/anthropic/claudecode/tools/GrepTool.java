package com.anthropic.claudecode.tools;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-Java grep over a directory tree. Modes:
 *   - "files_with_matches" (default): print file paths with at least one match
 *   - "content": print "path:line:line-content"
 *   - "count": print "path:count"
 *
 * No ripgrep dependency. Skips common heavy directories (.git, node_modules, build, .gradle, target).
 */
public final class GrepTool implements Tool {

    private static final int DEFAULT_HEAD_LIMIT = 250;
    private static final List<String> SKIP_DIRS = List.of(
            ".git", "node_modules", "build", ".gradle", "target", ".idea", "out", "dist", ".venv"
    );

    @Override
    public String name() { return "Grep"; }

    @Override
    public ToolKind kind() { return ToolKind.READ_ONLY; }

    @Override
    public String description() {
        return """
               Search file contents using Java regex syntax (PCRE-like, NOT ripgrep).

               Usage:
               - pattern: required regex
               - path: directory or single file to search (defaults to cwd)
               - glob: optional glob filter (e.g. "*.java", "**/*.kt")
               - output_mode: "files_with_matches" (default), "content", or "count"
               - case_insensitive: boolean
               - head_limit: cap output (default 250)
               """;
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "pattern", Map.of("type", "string"),
                        "path", Map.of("type", "string"),
                        "glob", Map.of("type", "string"),
                        "output_mode", Map.of("type", "string", "enum", List.of("files_with_matches", "content", "count")),
                        "case_insensitive", Map.of("type", "boolean"),
                        "head_limit", Map.of("type", "integer")
                ),
                "required", List.of("pattern")
        );
    }

    @Override
    public ToolResult execute(JsonNode input, ToolContext ctx) {
        String pat = input.path("pattern").asText("");
        if (pat.isBlank()) return ToolResult.error("pattern is required");

        String rootStr = input.path("path").asText("");
        Path root = rootStr.isBlank() ? ctx.cwd() : Path.of(rootStr).isAbsolute() ? Path.of(rootStr) : ctx.cwd().resolve(rootStr);
        if (!Files.exists(root)) return ToolResult.error("path does not exist: " + root);

        String glob = input.path("glob").asText(null);
        String mode = input.path("output_mode").asText("files_with_matches");
        boolean ci = input.path("case_insensitive").asBoolean(false);
        int headLimit = input.path("head_limit").asInt(DEFAULT_HEAD_LIMIT);
        if (headLimit <= 0) headLimit = DEFAULT_HEAD_LIMIT;

        Pattern regex;
        try {
            regex = Pattern.compile(pat, ci ? Pattern.CASE_INSENSITIVE : 0);
        } catch (Exception e) {
            return ToolResult.error("Invalid regex: " + e.getMessage());
        }

        PathMatcher globMatcher = glob == null
                ? null
                : FileSystems.getDefault().getPathMatcher("glob:" + glob);

        List<Path> targets = new ArrayList<>();
        try {
            if (Files.isRegularFile(root)) {
                targets.add(root);
            } else {
                Files.walkFileTree(root, new SimpleFileVisitor<>() {
                    @Override
                    public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                        String n = dir.getFileName() == null ? "" : dir.getFileName().toString();
                        if (SKIP_DIRS.contains(n)) return FileVisitResult.SKIP_SUBTREE;
                        return FileVisitResult.CONTINUE;
                    }
                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                        if (attrs.isRegularFile()) {
                            if (globMatcher == null || globMatcher.matches(file.getFileName())
                                    || globMatcher.matches(root.relativize(file))) {
                                targets.add(file);
                            }
                        }
                        return FileVisitResult.CONTINUE;
                    }
                });
            }
        } catch (IOException e) {
            return ToolResult.error("Walk failed: " + e.getMessage());
        }

        StringBuilder out = new StringBuilder();
        int emitted = 0;
        outer:
        for (Path f : targets) {
            try {
                if (!isProbablyText(f)) continue;
                List<String> lines = Files.readAllLines(f, StandardCharsets.UTF_8);
                int count = 0;
                List<String> contentLines = new ArrayList<>();
                for (int i = 0; i < lines.size(); i++) {
                    Matcher m = regex.matcher(lines.get(i));
                    if (m.find()) {
                        count++;
                        if ("content".equals(mode)) {
                            contentLines.add(f + ":" + (i + 1) + ":" + lines.get(i));
                        }
                    }
                }
                if (count == 0) continue;
                switch (mode) {
                    case "content" -> {
                        for (String s : contentLines) {
                            if (emitted++ >= headLimit) { out.append("[truncated]\n"); break outer; }
                            out.append(s).append('\n');
                        }
                    }
                    case "count" -> {
                        if (emitted++ >= headLimit) { out.append("[truncated]\n"); break outer; }
                        out.append(f).append(':').append(count).append('\n');
                    }
                    default -> { // files_with_matches
                        if (emitted++ >= headLimit) { out.append("[truncated]\n"); break outer; }
                        out.append(f).append('\n');
                    }
                }
            } catch (IOException e) {
                // skip unreadable / binary (includes MalformedInputException)
            }
        }
        if (emitted == 0) return ToolResult.ok("No matches found.");
        return ToolResult.ok(out.toString());
    }

    /** Quick heuristic: treat files with a NUL byte in the first 8KB as binary. */
    private static boolean isProbablyText(Path f) {
        try (var in = Files.newInputStream(f)) {
            byte[] buf = new byte[8192];
            int n = in.read(buf);
            for (int i = 0; i < n; i++) if (buf[i] == 0) return false;
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
