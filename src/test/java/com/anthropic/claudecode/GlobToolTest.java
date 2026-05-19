package com.anthropic.claudecode;

import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolResult;
import com.anthropic.claudecode.tools.simple.GlobTool;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class GlobToolTest {

    @Test void recursiveStarStarMatchesNestedPaths(@TempDir Path tmp) throws Exception {
        Files.createDirectories(tmp.resolve("a/b"));
        Files.writeString(tmp.resolve("a/b/foo.java"), "x");
        Files.writeString(tmp.resolve("a/bar.txt"), "x");
        Files.writeString(tmp.resolve("baz.java"), "x");

        GlobTool tool = new GlobTool();
        ObjectMapper m = new ObjectMapper();
        ToolResult r = tool.execute(m.readTree("{\"pattern\":\"**/*.java\"}"), new ToolContext(tmp));

        assertFalse(r.isError());
        assertTrue(r.content().contains("foo.java"));
        assertTrue(r.content().contains("baz.java"));
        assertFalse(r.content().contains("bar.txt"));
    }

    @Test void skipsHeavyDirectories(@TempDir Path tmp) throws Exception {
        Files.createDirectories(tmp.resolve("node_modules/x"));
        Files.writeString(tmp.resolve("node_modules/x/skip.java"), "x");
        Files.writeString(tmp.resolve("keep.java"), "x");

        GlobTool tool = new GlobTool();
        ObjectMapper m = new ObjectMapper();
        ToolResult r = tool.execute(m.readTree("{\"pattern\":\"**/*.java\"}"), new ToolContext(tmp));

        assertTrue(r.content().contains("keep.java"));
        assertFalse(r.content().contains("skip.java"), "node_modules content must be skipped");
    }

    @Test void blankPatternRejected(@TempDir Path tmp) throws Exception {
        GlobTool tool = new GlobTool();
        ObjectMapper m = new ObjectMapper();
        ToolResult r = tool.execute(m.readTree("{\"pattern\":\"\"}"), new ToolContext(tmp));
        assertTrue(r.isError());
    }
}
