package com.anthropic.claudecode;

import com.anthropic.claudecode.tools.todos.TodoItem;
import com.anthropic.claudecode.tools.todos.TodoStore;
import com.anthropic.claudecode.tools.todos.TodoWriteTool;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TodoStoreTest {

    @Test void replaceReplacesPreviousList() {
        TodoStore s = new TodoStore();
        s.replace(List.of(new TodoItem("first", "first-ing", TodoItem.Status.pending)));
        s.replace(List.of(new TodoItem("second", "second-ing", TodoItem.Status.completed)));
        assertEquals(1, s.snapshot().size());
        assertEquals("second", s.snapshot().get(0).content());
        assertEquals(TodoItem.Status.completed, s.snapshot().get(0).status());
    }

    @Test void renderUsesActiveFormForInProgress() {
        TodoStore s = new TodoStore();
        s.replace(List.of(
                new TodoItem("write code", "writing code", TodoItem.Status.in_progress),
                new TodoItem("done thing", "doing thing", TodoItem.Status.completed)
        ));
        String r = s.render();
        assertTrue(r.contains("writing code"), "in_progress should render activeForm");
        assertTrue(r.contains("done thing"), "completed should render content");
        assertTrue(r.contains("✓"));
        assertTrue(r.contains("▶"));
    }

    @Test void writeToolRejectsMultipleInProgress() throws Exception {
        TodoStore store = new TodoStore();
        TodoWriteTool tool = new TodoWriteTool(store);
        ObjectMapper m = new ObjectMapper();
        String body = """
                { "todos": [
                  {"content":"a","activeForm":"ing-a","status":"in_progress"},
                  {"content":"b","activeForm":"ing-b","status":"in_progress"}
                ]}""";
        var result = tool.execute(m.readTree(body), null);
        assertTrue(result.isError(), "two in_progress items must be rejected");
        assertEquals(0, store.snapshot().size(), "store must remain unchanged on validation error");
    }

    @Test void writeToolAcceptsValidList() throws Exception {
        TodoStore store = new TodoStore();
        TodoWriteTool tool = new TodoWriteTool(store);
        ObjectMapper m = new ObjectMapper();
        String body = """
                { "todos": [
                  {"content":"a","activeForm":"ing-a","status":"pending"},
                  {"content":"b","activeForm":"ing-b","status":"in_progress"}
                ]}""";
        var result = tool.execute(m.readTree(body), null);
        assertFalse(result.isError());
        assertEquals(2, store.snapshot().size());
    }
}
