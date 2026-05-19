package com.anthropic.claudecode;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolKind;
import com.anthropic.claudecode.tools.ToolRegistry;
import com.anthropic.claudecode.tools.ToolResult;
import com.anthropic.claudecode.tools.search.ToolSearchTool;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ToolSearchTest {

    private static Tool fake(String name, String desc) {
        return new Tool() {
            @Override public String name() { return name; }
            @Override public String description() { return desc; }
            @Override public ToolKind kind() { return ToolKind.READ_ONLY; }
            @Override public Map<String, Object> inputSchema() { return Map.of("type", "object"); }
            @Override public ToolResult execute(JsonNode input, ToolContext ctx) { return ToolResult.ok(""); }
        };
    }

    @Test void selectsExactNames() throws Exception {
        ToolRegistry reg = new ToolRegistry()
                .register(fake("Read", "read file"))
                .register(fake("Write", "write file"))
                .register(fake("Bash", "shell"));
        ToolSearchTool tool = new ToolSearchTool(reg);
        ObjectMapper m = new ObjectMapper();
        ToolResult r = tool.execute(m.readTree("{\"query\":\"select:Read,Bash\"}"), null);

        assertFalse(r.isError());
        assertTrue(r.content().contains("Read"));
        assertTrue(r.content().contains("Bash"));
        assertFalse(r.content().contains("Write"));
    }

    @Test void keywordSearchMatchesDescription() throws Exception {
        ToolRegistry reg = new ToolRegistry()
                .register(fake("Read", "reads a single file"))
                .register(fake("Glob", "matches file patterns"))
                .register(fake("Bash", "executes shell commands"));
        ToolSearchTool tool = new ToolSearchTool(reg);
        ObjectMapper m = new ObjectMapper();
        ToolResult r = tool.execute(m.readTree("{\"query\":\"shell\"}"), null);

        assertFalse(r.isError());
        assertTrue(r.content().contains("Bash"));
        assertFalse(r.content().contains("Glob"));
    }
}
