package com.anthropic.claudecode;

import com.anthropic.claudecode.api.AnthropicClient;
import com.anthropic.claudecode.session.SessionServices;
import com.anthropic.claudecode.session.SessionState;
import com.anthropic.claudecode.session.UserInputProvider;
import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolResult;
import com.anthropic.claudecode.tools.notebook.NotebookEditTool;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;

class NotebookEditToolTest {

    private static final String NB = """
            {
              "cells": [
                { "id": "a", "cell_type": "code",     "source": "print(1)", "outputs": [{"text":"1"}], "execution_count": 1 },
                { "id": "b", "cell_type": "markdown", "source": "# H" }
              ],
              "metadata": {},
              "nbformat": 4,
              "nbformat_minor": 5
            }
            """;

    private ToolContext ctx() {
        SessionServices svc = SessionServices.builder(
                new AnthropicClient("test", "model"), new ObjectMapper(),
                UserInputProvider.NONE, Executors.newSingleThreadExecutor()).build();
        return new ToolContext(svc, new SessionState(Path.of(".").toAbsolutePath()));
    }

    @Test void replaceUpdatesSourceAndClearsOutputs(@TempDir Path tmp) throws Exception {
        Path nb = tmp.resolve("n.ipynb");
        Files.writeString(nb, NB);

        ObjectMapper m = new ObjectMapper();
        JsonNode input = m.readTree("{\"notebook_path\":\"" + nb + "\",\"cell_id\":\"a\","
                + "\"new_source\":\"print(2)\"}");
        ToolResult r = new NotebookEditTool().execute(input, ctx());
        assertFalse(r.isError(), r.content());

        JsonNode after = m.readTree(Files.readString(nb));
        JsonNode cell = after.path("cells").get(0);
        assertEquals("print(2)", cell.path("source").asText());
        assertEquals(0, cell.path("outputs").size(), "outputs must be cleared on code-cell replace");
        assertTrue(cell.path("execution_count").isNull());
    }

    @Test void insertAddsCellAfterTarget(@TempDir Path tmp) throws Exception {
        Path nb = tmp.resolve("n.ipynb");
        Files.writeString(nb, NB);

        ObjectMapper m = new ObjectMapper();
        JsonNode input = m.readTree("{\"notebook_path\":\"" + nb + "\",\"cell_id\":\"a\","
                + "\"new_source\":\"# new\",\"edit_mode\":\"insert\",\"cell_type\":\"markdown\"}");
        ToolResult r = new NotebookEditTool().execute(input, ctx());
        assertFalse(r.isError(), r.content());

        JsonNode after = m.readTree(Files.readString(nb));
        assertEquals(3, after.path("cells").size());
        assertEquals("markdown", after.path("cells").get(1).path("cell_type").asText());
    }

    @Test void deleteRemovesCellById(@TempDir Path tmp) throws Exception {
        Path nb = tmp.resolve("n.ipynb");
        Files.writeString(nb, NB);

        ObjectMapper m = new ObjectMapper();
        JsonNode input = m.readTree("{\"notebook_path\":\"" + nb + "\",\"cell_id\":\"b\","
                + "\"new_source\":\"\",\"edit_mode\":\"delete\"}");
        ToolResult r = new NotebookEditTool().execute(input, ctx());
        assertFalse(r.isError(), r.content());

        JsonNode after = m.readTree(Files.readString(nb));
        assertEquals(1, after.path("cells").size());
        assertEquals("a", after.path("cells").get(0).path("id").asText());
    }

    @Test void missingCellReturnsError(@TempDir Path tmp) throws Exception {
        Path nb = tmp.resolve("n.ipynb");
        Files.writeString(nb, NB);

        ObjectMapper m = new ObjectMapper();
        JsonNode input = m.readTree("{\"notebook_path\":\"" + nb + "\",\"cell_id\":\"nope\","
                + "\"new_source\":\"x\"}");
        ToolResult r = new NotebookEditTool().execute(input, ctx());
        assertTrue(r.isError());
    }
}
