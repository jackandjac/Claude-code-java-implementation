package com.anthropic.claudecode.tools.lsp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Loads LSP server configs.
 *
 * <p>Sources (later overrides earlier on name collision):
 * <ol>
 *   <li>{@code ~/.claude-code-java/lsp.json}</li>
 *   <li>{@code <cwd>/.lsp.json}</li>
 * </ol>
 *
 * <p>Format:
 * <pre>
 * {
 *   "languageServers": {
 *     "typescript": { "command": "typescript-language-server", "args": ["--stdio"], "extensions": ["ts","tsx","js"] },
 *     "rust":       { "command": "rust-analyzer", "extensions": ["rs"] }
 *   }
 * }
 * </pre>
 */
public final class LspConfigLoader {

    private final ObjectMapper json;

    public LspConfigLoader(ObjectMapper json) { this.json = json; }

    public List<LspServerConfig> load(Path cwd) {
        Map<String, LspServerConfig> merged = new HashMap<>();
        Path home = Path.of(System.getProperty("user.home"), ".claude-code-java", "lsp.json");
        Path proj = cwd.resolve(".lsp.json");
        for (Path p : List.of(home, proj)) {
            for (LspServerConfig c : tryLoad(p)) merged.put(c.name(), c);
        }
        return new ArrayList<>(merged.values());
    }

    private List<LspServerConfig> tryLoad(Path file) {
        if (!Files.isRegularFile(file)) return List.of();
        try {
            JsonNode root = json.readTree(Files.readString(file));
            JsonNode servers = root.path("languageServers");
            if (!servers.isObject()) return List.of();
            List<LspServerConfig> out = new ArrayList<>();
            for (Iterator<Map.Entry<String, JsonNode>> it = servers.fields(); it.hasNext(); ) {
                Map.Entry<String, JsonNode> e = it.next();
                LspServerConfig c = parse(e.getKey(), e.getValue());
                if (c != null) out.add(c);
            }
            return out;
        } catch (IOException ignore) {
            return List.of();
        }
    }

    private LspServerConfig parse(String name, JsonNode node) {
        String command = node.path("command").asText("");
        if (command.isEmpty()) return null;
        List<String> args = new ArrayList<>();
        if (node.path("args").isArray()) for (JsonNode a : node.get("args")) args.add(a.asText());
        List<String> exts = new ArrayList<>();
        if (node.path("extensions").isArray()) for (JsonNode e : node.get("extensions")) exts.add(e.asText());
        return new LspServerConfig(name, command, args, exts);
    }
}
