package com.anthropic.claudecode.tools;

/**
 * Output of a tool call. `isError` maps directly to the Anthropic API's tool_result.is_error flag.
 */
public record ToolResult(String content, boolean isError) {
    public static ToolResult ok(String content) { return new ToolResult(content, false); }
    public static ToolResult error(String content) { return new ToolResult(content, true); }
}
