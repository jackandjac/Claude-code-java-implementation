package com.anthropic.claudecode;

import com.anthropic.claudecode.tools.skill.SkillEntry;
import com.anthropic.claudecode.tools.skill.SkillRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class SkillRegistryTest {

    /** Reaches into the package-private parse() helper to verify frontmatter handling. */
    private static SkillEntry parse(String name, String content) throws Exception {
        Method m = SkillRegistry.class.getDeclaredMethod("parse", String.class, String.class, Path.class);
        m.setAccessible(true);
        return (SkillEntry) m.invoke(null, name, content, Path.of("/tmp/SKILL.md"));
    }

    @Test void parsesDescriptionAndAllowedTools() throws Exception {
        SkillEntry e = parse("commit", """
                ---
                description: writes a good commit message
                allowed-tools: Read, Bash, Edit
                ---
                # Steps
                1. Check status.
                """);
        assertEquals("commit", e.name);
        assertEquals("writes a good commit message", e.description);
        assertEquals(3, e.allowedTools.size());
        assertTrue(e.allowedTools.contains("Bash"));
        assertTrue(e.body.startsWith("# Steps"));
    }

    @Test void missingFrontmatterIsTreatedAsBody() throws Exception {
        SkillEntry e = parse("readme", "# Just a body\n");
        assertEquals("", e.description);
        assertTrue(e.allowedTools.isEmpty());
        assertTrue(e.body.contains("Just a body"));
    }

    @Test void unknownKeysAreIgnored() throws Exception {
        SkillEntry e = parse("x", """
                ---
                description: ok
                unknown_key: value
                model: opus
                ---
                Body
                """);
        assertEquals("ok", e.description);
        assertTrue(e.allowedTools.isEmpty());
    }

    @Test void registryLoadsSkillFromDisk(@TempDir Path tmp) throws Exception {
        Path skillDir = tmp.resolve(".claude-code-java/skills/sample");
        Files.createDirectories(skillDir);
        Files.writeString(skillDir.resolve("SKILL.md"), """
                ---
                description: hello
                ---
                Body.
                """);
        SkillRegistry r = new SkillRegistry();
        r.reload(tmp);
        SkillEntry e = r.get("sample").orElseThrow();
        assertEquals("hello", e.description);
        assertTrue(e.body.contains("Body."));
    }
}
