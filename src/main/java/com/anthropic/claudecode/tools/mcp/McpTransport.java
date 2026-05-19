package com.anthropic.claudecode.tools.mcp;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.Closeable;
import java.io.IOException;

/**
 * Bidirectional JSON-RPC transport for one MCP server.
 *
 * <p>Implementations must be safe for use from one writer thread plus one reader thread.
 * {@link #send} is called by {@link McpClient} on the caller's thread; {@link #receive}
 * is called by a dedicated reader thread inside {@link McpClient}.
 */
public interface McpTransport extends Closeable {

    /** Connect / spawn / open. Idempotent: a second call is a no-op. */
    void open() throws IOException;

    /** Send one JSON-RPC message. May be a request, response, or notification. */
    void send(JsonNode message) throws IOException;

    /**
     * Block until the next JSON-RPC message arrives. Returns null when the stream ends.
     *
     * <p><b>Single-reader contract:</b> only one thread may call {@code receive()} on a
     * given transport. Implementations are not required to be safe for concurrent readers
     * (e.g. {@link StdioTransport} multiplexes a single {@code BufferedReader}). In this
     * codebase the sole reader is the {@link McpClient}'s read loop thread.
     */
    JsonNode receive() throws IOException;
}
