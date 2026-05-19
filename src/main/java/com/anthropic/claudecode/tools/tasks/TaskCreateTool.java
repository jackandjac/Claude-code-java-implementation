package com.anthropic.claudecode.tools.tasks;

import com.anthropic.claudecode.agent.SystemPrompt;
import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolKind;
import com.anthropic.claudecode.tools.ToolRegistry;
import com.anthropic.claudecode.tools.ToolResult;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Creates and starts a background task. The task runs as a subagent on the session's background
 * executor. Returns the task id immediately; poll TaskGet / TaskOutput for status and output.
 */
public final class TaskCreateTool implements Tool {

    @Override public String name() { return "TaskCreate"; }
    @Override public ToolKind kind() { return ToolKind.META; }

    @Override
    public String description() {
        return """
               Create a background task (async subagent). Returns task id.
               - name: short human label
               - description: longer explanation
               - prompt: the actual task for the subagent
               - allowedTools: optional list of tool names to expose (default = all except Agent/TaskCreate)
               """;
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "name", Map.of("type", "string"),
                        "description", Map.of("type", "string"),
                        "prompt", Map.of("type", "string"),
                        "allowedTools", Map.of("type", "array", "items", Map.of("type", "string"))
                ),
                "required", List.of("name", "prompt")
        );
    }

    @Override
    public ToolResult execute(JsonNode input, ToolContext ctx) {
        if (ctx.svc == null) return ToolResult.error("SessionServices not configured");
        TaskRegistry reg = ctx.svc.taskRegistry();
        if (reg == null) return ToolResult.error("TaskRegistry not configured");
        ToolRegistry tools = ctx.svc.toolRegistry();
        if (tools == null) return ToolResult.error("ToolRegistry not configured");

        String name = input.path("name").asText("");
        String prompt = input.path("prompt").asText("");
        if (name.isBlank() || prompt.isBlank()) return ToolResult.error("name and prompt are required");
        String description = input.path("description").asText("");

        List<String> allow = new ArrayList<>();
        JsonNode a = input.path("allowedTools");
        if (a.isArray()) for (JsonNode n : a) allow.add(n.asText());

        List<Tool> allowedTools = new ArrayList<>();
        for (Tool t : tools.all()) {
            if (t.name().equals("Agent") || t.name().equals("TaskCreate")) continue;
            if (allow.isEmpty() || allow.contains(t.name())) allowedTools.add(t);
        }

        String sys = ctx.svc.systemPrompt() == null
                ? SystemPrompt.defaultPrompt(ctx.cwd().toString(), System.getProperty("os.name"))
                : ctx.svc.systemPrompt();

        TaskRecord rec = reg.create(name, description, prompt, sys, allowedTools);
        return ToolResult.ok("Task created: " + rec.id + " (status=" + rec.status + ")");
    }
}
