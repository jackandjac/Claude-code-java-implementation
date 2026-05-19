package com.anthropic.claudecode.tools.worktree;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolKind;
import com.anthropic.claudecode.tools.ToolResult;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;

/**
 * Removes a previously-created worktree via {@code git worktree remove --force}. The associated
 * branch is left in place (the user may want to merge/inspect it).
 */
public final class ExitWorktreeTool implements Tool {

    @Override public String name() { return "ExitWorktree"; }
    @Override public ToolKind kind() { return ToolKind.MUTATING; }

    @Override
    public String description() {
        return "Remove a worktree by id (returned from EnterWorktree). The branch is preserved.";
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "id", Map.of("type", "string", "description", "Worktree id from EnterWorktree")
                ),
                "required", List.of("id")
        );
    }

    @Override
    public ToolResult execute(JsonNode input, ToolContext ctx) {
        if (ctx.svc == null || ctx.svc.worktreeManager() == null) {
            return ToolResult.error("WorktreeManager not configured");
        }
        String id = input.path("id").asText("");
        if (id.isBlank()) return ToolResult.error("id is required");
        WorktreeManager mgr = ctx.svc.worktreeManager();
        try {
            boolean ok = mgr.remove(id, ctx.cwd());
            if (!ok) return ToolResult.error("No worktree with id: " + id);
            return ToolResult.ok("Worktree removed: " + id);
        } catch (Exception ex) {
            return ToolResult.error("ExitWorktree failed: " + ex.getMessage());
        }
    }
}
