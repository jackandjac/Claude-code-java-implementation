package com.anthropic.claudecode;

import com.anthropic.claudecode.tools.mcp.McpConfigLoader;
import com.anthropic.claudecode.tools.mcp.McpServerConfig;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class McpConfigLoaderTest {

    @Test void loadsStdioAndSseServersFromProjectFile(@TempDir Path tmp) throws Exception {
        Files.writeString(tmp.resolve(".mcp.json"), """
                {
                  "mcpServers": {
                    "github": { "type":"stdio", "command":"node", "args":["s.js"], "env":{"K":"V"} },
                    "remote": { "type":"sse",   "url":"https://example.com/mcp", "headers":{"Authorization":"Bearer t"} }
                  }
                }
                """);
        McpConfigLoader loader = new McpConfigLoader(new ObjectMapper());
        List<McpServerConfig> configs = loader.load(tmp);

        assertEquals(2, configs.size());
        McpServerConfig stdio = configs.stream().filter(c -> c.name().equals("github")).findFirst().orElseThrow();
        assertEquals("stdio", stdio.type());
        assertEquals("node", stdio.command());
        assertEquals(List.of("s.js"), stdio.args());
        assertEquals("V", stdio.env().get("K"));

        McpServerConfig sse = configs.stream().filter(c -> c.name().equals("remote")).findFirst().orElseThrow();
        assertEquals("sse", sse.type());
        assertEquals("https://example.com/mcp", sse.url());
        assertEquals("Bearer t", sse.headers().get("Authorization"));
    }

    @Test void missingFileReturnsEmpty(@TempDir Path tmp) {
        McpConfigLoader loader = new McpConfigLoader(new ObjectMapper());
        assertTrue(loader.load(tmp).isEmpty());
    }

    @Test void malformedFileIsTolerated(@TempDir Path tmp) throws Exception {
        Files.writeString(tmp.resolve(".mcp.json"), "{ not valid");
        McpConfigLoader loader = new McpConfigLoader(new ObjectMapper());
        assertTrue(loader.load(tmp).isEmpty(), "broken json must not crash startup");
    }
}
