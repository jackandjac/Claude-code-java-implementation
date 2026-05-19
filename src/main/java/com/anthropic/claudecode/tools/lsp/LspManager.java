package com.anthropic.claudecode.tools.lsp;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Owns the lifecycle of all configured LSP clients and routes a file path to the
 * appropriate one via its file extension.
 *
 * <p>{@link #startAll} launches every configured server in sequence; failures are
 * captured per-server so the {@code LspTool} can report them.
 */
public final class LspManager {

    private final ObjectMapper json;
    private final Map<String, LspClient> clients = new LinkedHashMap<>();
    private final Map<String, String> failures = new LinkedHashMap<>();
    private Path workspace;

    public LspManager(ObjectMapper json) { this.json = json; }

    public synchronized void startAll(List<LspServerConfig> configs, Path workspace) {
        this.workspace = workspace;
        for (LspServerConfig cfg : configs) {
            try {
                LspClient c = new LspClient(cfg, json);
                c.start(workspace);
                clients.put(cfg.name(), c);
            } catch (IOException e) {
                failures.put(cfg.name(), e.getClass().getSimpleName() + ": " + e.getMessage());
            }
        }
    }

    public synchronized LspClient clientFor(Path file) {
        String n = file.getFileName().toString();
        int dot = n.lastIndexOf('.');
        if (dot < 0) return null;
        String ext = n.substring(dot + 1).toLowerCase();
        for (LspClient c : clients.values()) {
            if (c.extensions().contains(ext)) return c;
        }
        return null;
    }

    public Map<String, String> failures() { return Map.copyOf(failures); }
    public List<String> activeServers() { return new ArrayList<>(clients.keySet()); }
    public Path workspace() { return workspace; }

    public void closeAll() {
        for (LspClient c : clients.values()) {
            try { c.close(); } catch (Exception ignore) { /* shutdown */ }
        }
        clients.clear();
    }
}
