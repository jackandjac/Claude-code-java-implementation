package com.anthropic.claudecode.tools.skill;

import java.nio.file.Path;
import java.util.List;

/**
 * A loaded skill: a Markdown file that teaches the model a procedure.
 *
 * <p>Stored on disk at {@code ~/.claude-code-java/skills/<name>/SKILL.md} (user)
 * or {@code <cwd>/.claude-code-java/skills/<name>/SKILL.md} (project).
 *
 * <p>The file format is YAML frontmatter followed by Markdown body:
 * <pre>
 * ---
 * description: short one-liner shown in the Skill tool catalog
 * allowed-tools: Read, Write, Bash
 * ---
 * # Steps
 * 1. Read the file
 * ...
 * </pre>
 *
 * <p>{@code allowedTools} is empty when no constraint is declared.
 */
public final class SkillEntry {
    public final String name;
    public final String description;
    public final String body;
    public final List<String> allowedTools;
    public final Path source;

    public SkillEntry(String name, String description, String body,
                      List<String> allowedTools, Path source) {
        this.name = name;
        this.description = description;
        this.body = body;
        this.allowedTools = List.copyOf(allowedTools);
        this.source = source;
    }
}
