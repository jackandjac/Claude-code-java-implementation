package com.anthropic.claudecode;

import com.anthropic.claudecode.tools.lsp.LspConfigLoader;
import com.anthropic.claudecode.tools.lsp.LspServerConfig;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LspConfigLoaderTest {

    @Test void loadsServersWithExtensions(@TempDir Path tmp) throws Exception {
        Files.writeString(tmp.resolve(".lsp.json"), """
                {
                  "languageServers": {
                    "typescript": { "command": "tsls", "args": ["--stdio"], "extensions": ["ts","tsx",".js"] }
                  }
                }
                """);
        List<LspServerConfig> configs = new LspConfigLoader(new ObjectMapper()).load(tmp);
        assertEquals(1, configs.size());
        LspServerConfig ts = configs.get(0);
        assertEquals("typescript", ts.name());
        assertEquals(List.of("--stdio"), ts.args());
        // The "." prefix on .js should be normalized away.
        assertTrue(ts.fileExtensions().contains("ts"));
        assertTrue(ts.fileExtensions().contains("tsx"));
        assertTrue(ts.fileExtensions().contains("js"));
    }

    @Test void serverWithoutCommandIsSkipped(@TempDir Path tmp) throws Exception {
        Files.writeString(tmp.resolve(".lsp.json"), """
                { "languageServers": { "broken": { "extensions": ["x"] } } }
                """);
        assertTrue(new LspConfigLoader(new ObjectMapper()).load(tmp).isEmpty());
    }
}
