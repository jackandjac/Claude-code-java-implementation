package com.anthropic.claudecode.tools.todos;

/** Single todo entry. Mirrors the original tool's tri-state status model. */
public record TodoItem(String content, String activeForm, Status status) {
    public enum Status { pending, in_progress, completed }
}
