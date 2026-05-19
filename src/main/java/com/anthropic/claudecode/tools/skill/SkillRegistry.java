package com.anthropic.claudecode.tools.skill;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Discovers and parses skill markdown files from disk.
 *
 * <p>Search roots (in order, later wins on name collision):
 * <ol>
 *   <li>{@code ~/.claude-code-java/skills/} — user-global</li>
 *   <li>{@code <cwd>/.claude-code-java/skills/} — project-local</li>
 * </ol>
 *
 * <p>Each immediate subdirectory containing a {@code SKILL.md} file becomes one skill;
 * the directory name is the skill name.
 *
 * <p>Loading is one-shot at startup. Call {@link #reload(Path)} to re-scan.
 */
public final class SkillRegistry {

    private final Map<String, SkillEntry> skills = new LinkedHashMap<>();

    public synchronized Optional<SkillEntry> get(String name) {
        return Optional.ofNullable(skills.get(name));
    }

    public synchronized Collection<SkillEntry> all() {
        return new ArrayList<>(skills.values());
    }

    /** Re-scan both roots. Existing entries are replaced. */
    public synchronized void reload(Path cwd) {
        skills.clear();
        Path home = Path.of(System.getProperty("user.home"), ".claude-code-java", "skills");
        Path proj = cwd.resolve(".claude-code-java").resolve("skills");
        scan(home);
        scan(proj);
    }

    private void scan(Path root) {
        if (!Files.isDirectory(root)) return;
        try (Stream<Path> dirs = Files.list(root)) {
            dirs.filter(Files::isDirectory).forEach(this::loadSkill);
        } catch (IOException ignore) {
            // Silently skip unreadable roots; skills are optional.
        }
    }

    private void loadSkill(Path dir) {
        Path md = dir.resolve("SKILL.md");
        if (!Files.isRegularFile(md)) return;
        try {
            String content = Files.readString(md);
            SkillEntry e = parse(dir.getFileName().toString(), content, md);
            skills.put(e.name, e);
        } catch (IOException ignore) {
            // Skip unreadable skill files.
        }
    }

    /** Parses a SKILL.md content string. Visible for testing. */
    static SkillEntry parse(String name, String content, Path source) {
        String description = "";
        List<String> allowed = new ArrayList<>();
        String body = content;
        if (content.startsWith("---")) {
            int end = content.indexOf("\n---", 3);
            if (end > 0) {
                String front = content.substring(3, end).trim();
                body = content.substring(end + 4).stripLeading();
                for (String line : front.split("\n")) {
                    int colon = line.indexOf(':');
                    if (colon < 0) continue;
                    String key = line.substring(0, colon).trim().toLowerCase();
                    String val = line.substring(colon + 1).trim();
                    if (val.startsWith("\"") && val.endsWith("\"") && val.length() >= 2) {
                        val = val.substring(1, val.length() - 1);
                    }
                    switch (key) {
                        case "description" -> description = val;
                        case "allowed-tools", "allowedtools" -> {
                            for (String t : val.split(",")) {
                                String trimmed = t.trim();
                                if (!trimmed.isEmpty()) allowed.add(trimmed);
                            }
                        }
                        default -> { /* ignore unknown keys for forward-compat */ }
                    }
                }
            }
        }
        return new SkillEntry(name, description, body, allowed, source);
    }
}
