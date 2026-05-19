package com.anthropic.claudecode.tools.worktree;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolKind;
import com.anthropic.claudecode.tools.ToolResult;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;

/**
 * Creates a new git worktree on the named branch. The worktree path is returned so subsequent
 * file operations can target it via absolute paths. The session's cwd is NOT mutated — concurrent
 * tasks must remain isolated.
 */
public final class EnterWorktreeTool implements Tool {

    @Override public String name() { return "EnterWorktree"; }
    @Override public ToolKind kind() { return ToolKind.MUTATING; }

    @Override
    public String description() {
        return "Create a new git worktree on the named branch. Returns the worktree path and id. "
                + "Subsequent file operations should pass absolute paths under this worktree. "
                + "Does not change the session's working directory.";
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "branch", Map.of("type", "string", "description", "Branch name (created if missing)")
                ),
                "required", List.of("branch")
        );
    }

    @Override
    public ToolResult execute(JsonNode input, ToolContext ctx) {
        if (ctx.svc == null || ctx.svc.worktreeManager() == null) {
            return ToolResult.error("WorktreeManager not configured");
        }
        String branch = input.path("branch").asText("");
        if (branch.isBlank()) return ToolResult.error("branch is required");
        WorktreeManager mgr = ctx.svc.worktreeManager();
        try {
            WorktreeManager.Entry e = mgr.create(ctx.cwd(), branch);
            return ToolResult.ok("Worktree created: id=" + e.id() + "  path=" + e.path() + "  branch=" + e.branch());
        } catch (Exception ex) {
            return ToolResult.error("EnterWorktree failed: " + ex.getMessage());
        }
    }
}
