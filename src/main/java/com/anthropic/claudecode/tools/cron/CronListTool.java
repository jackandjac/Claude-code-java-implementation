package com.anthropic.claudecode.tools.cron;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolKind;
import com.anthropic.claudecode.tools.ToolResult;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.Map;

/** Lists all scheduled cron entries. */
public final class CronListTool implements Tool {

    @Override public String name() { return "CronList"; }
    @Override public ToolKind kind() { return ToolKind.READ_ONLY; }

    @Override public String description() { return "List all scheduled cron entries."; }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of("type", "object", "properties", Map.of());
    }

    @Override
    public ToolResult execute(JsonNode input, ToolContext ctx) {
        CronScheduler sched = ctx.svc == null ? null : ctx.svc.cronScheduler();
        if (sched == null) return ToolResult.error("CronScheduler not configured");
        StringBuilder sb = new StringBuilder();
        for (CronEntry e : sched.all()) {
            sb.append(e.id).append('\t').append(e.expression).append("\truns=").append(e.runCount);
            if (e.lastRun != null) sb.append("\tlast=").append(e.lastRun);
            if (e.lastError != null) sb.append("\terr=").append(e.lastError);
            sb.append('\n');
        }
        return sb.length() == 0 ? ToolResult.ok("(no cron entries)") : ToolResult.ok(sb.toString());
    }
}
