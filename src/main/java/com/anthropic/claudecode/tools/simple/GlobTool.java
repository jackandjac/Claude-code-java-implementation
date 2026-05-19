package com.anthropic.claudecode.tools.simple;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolKind;
import com.anthropic.claudecode.tools.ToolResult;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Matches a glob pattern against the working directory tree. Returns matching file paths
 * (sorted by mtime descending, matching the original tool's behavior).
 *
 * <p>Skips heavy/irrelevant directories: .git, node_modules, build, .gradle, target, .idea, out, dist.
 */
public final class GlobTool implements Tool {

    private static final List<String> SKIP_DIRS = List.of(
            ".git", "node_modules", "build", ".gradle", "target", ".idea", "out", "dist", ".venv"
    );

    @Override public String name() { return "Glob"; }
    @Override public ToolKind kind() { return ToolKind.READ_ONLY; }

    @Override
    public String description() {
        return """
               Fast file pattern matching.

               Usage:
               - pattern: required glob (e.g. "**/*.java", "src/**/*.kt")
               - path: optional root directory (defaults to cwd)
               - head_limit: cap the number of results (default 200)
               Results are sorted newest-first by modification time.
               """;
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "pattern", Map.of("type", "string"),
                        "path", Map.of("type", "string"),
                        "head_limit", Map.of("type", "integer")
                ),
                "required", List.of("pattern")
        );
    }

    @Override
    public ToolResult execute(JsonNode input, ToolContext ctx) {
        String pattern = input.path("pattern").asText("");
        if (pattern.isBlank()) return ToolResult.error("pattern is required");

        String rootStr = input.path("path").asText("");
        Path root = rootStr.isBlank()
                ? ctx.cwd()
                : Path.of(rootStr).isAbsolute() ? Path.of(rootStr) : ctx.cwd().resolve(rootStr);
        if (!Files.exists(root)) return ToolResult.error("path does not exist: " + root);

        int headLimit = input.path("head_limit").asInt(200);
        if (headLimit <= 0) headLimit = 200;

        // Three matchers: full relative path, bare filename, and the last segment of the pattern
        // matched against filenames. Java's PathMatcher does NOT match "**/*.java" against
        // a top-level "baz.java" (because "**/" requires at least one directory), so we also
        // try the trailing segment alone against the filename. This mirrors the user's
        // intuition that "**/*.java" should find every .java file at any depth.
        PathMatcher fullMatcher = FileSystems.getDefault().getPathMatcher("glob:" + pattern);
        PathMatcher nameMatcher = FileSystems.getDefault().getPathMatcher("glob:" + pattern);
        String trailing = pattern;
        int lastSep = pattern.lastIndexOf('/');
        if (lastSep >= 0) trailing = pattern.substring(lastSep + 1);
        final PathMatcher trailingMatcher = FileSystems.getDefault().getPathMatcher("glob:" + trailing);

        List<Path> matches = new ArrayList<>();
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    String n = dir.getFileName() == null ? "" : dir.getFileName().toString();
                    if (SKIP_DIRS.contains(n)) return FileVisitResult.SKIP_SUBTREE;
                    return FileVisitResult.CONTINUE;
                }
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (!attrs.isRegularFile()) return FileVisitResult.CONTINUE;
                    Path rel = root.relativize(file);
                    if (fullMatcher.matches(rel)
                            || nameMatcher.matches(file.getFileName())
                            || trailingMatcher.matches(file.getFileName())) {
                        matches.add(file);
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            return ToolResult.error("Walk failed: " + e.getMessage());
        }

        matches.sort(Comparator.comparing((Path p) -> {
            try { return Files.getLastModifiedTime(p); } catch (IOException e) { return null; }
        }, Comparator.nullsLast(Comparator.reverseOrder())));

        if (matches.isEmpty()) return ToolResult.ok("No matches.");
        StringBuilder out = new StringBuilder();
        int n = Math.min(matches.size(), headLimit);
        for (int i = 0; i < n; i++) out.append(matches.get(i)).append('\n');
        if (matches.size() > headLimit) out.append("[truncated ").append(matches.size() - headLimit).append(" more]\n");
        return ToolResult.ok(out.toString());
    }
}
