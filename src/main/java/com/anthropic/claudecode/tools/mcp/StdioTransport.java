package com.anthropic.claudecode.tools.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * stdio MCP transport: spawns a subprocess, sends one JSON object per line to its stdin,
 * reads one JSON object per line from its stdout. Stderr is silently discarded; the user
 * sees connection errors only via tool results.
 */
public final class StdioTransport implements McpTransport {

    private final McpServerConfig cfg;
    private final ObjectMapper json;
    private Process process;
    private BufferedWriter writer;
    private BufferedReader reader;

    public StdioTransport(McpServerConfig cfg, ObjectMapper json) {
        this.cfg = cfg;
        this.json = json;
    }

    @Override
    public synchronized void open() throws IOException {
        if (process != null) return;
        List<String> cmd = new ArrayList<>();
        cmd.add(cfg.command());
        cmd.addAll(cfg.args());
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(false);
        Map<String, String> env = pb.environment();
        env.putAll(cfg.env());
        process = pb.start();
        // Drain stderr so the child does not block on a full pipe.
        Thread drain = new Thread(() -> {
            try (var in = process.getErrorStream()) {
                byte[] buf = new byte[4096];
                while (in.read(buf) >= 0) { /* discard */ }
            } catch (IOException ignore) { /* end of stream */ }
        }, "mcp-stderr-" + cfg.name());
        drain.setDaemon(true);
        drain.start();
        writer = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
        reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8));
    }

    @Override
    public synchronized void send(JsonNode message) throws IOException {
        if (writer == null) throw new IOException("transport not open");
        writer.write(json.writeValueAsString(message));
        writer.write('\n');
        writer.flush();
    }

    @Override
    public JsonNode receive() throws IOException {
        BufferedReader r = reader;
        if (r == null) throw new IOException("transport not open");
        String line = r.readLine();
        if (line == null) return null;
        return json.readTree(line);
    }

    @Override
    public synchronized void close() {
        try { if (writer != null) writer.close(); } catch (IOException ignore) { /* closing */ }
        try { if (reader != null) reader.close(); } catch (IOException ignore) { /* closing */ }
        if (process != null) {
            process.destroy();
            try {
                if (!process.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                process.destroyForcibly();
            }
        }
    }
}
