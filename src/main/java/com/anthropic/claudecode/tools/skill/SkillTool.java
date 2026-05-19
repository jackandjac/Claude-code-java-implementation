package com.anthropic.claudecode.tools.skill;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolKind;
import com.anthropic.claudecode.tools.ToolResult;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Loads a named skill from disk and returns its body so the model can follow the procedure.
 *
 * <p>Calling with no arguments lists available skills. Calling with {@code skill} returns the
 * full body, prefaced by the skill's base directory and (optionally) the list of allowed tools
 * the skill declared.
 */
public final class SkillTool implements Tool {

    @Override public String name() { return "Skill"; }
    @Override public ToolKind kind() { return ToolKind.READ_ONLY; }

    @Override
    public String description() {
        return """
               Load a project skill from ~/.claude-code-java/skills or ./.claude-code-java/skills.

               - Call with no `skill` argument to list available skills.
               - Call with `skill: "<name>"` to retrieve the full procedure markdown.

               Skills are author-written playbooks. Follow their instructions exactly.
               """;
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "skill", Map.of("type", "string", "description", "Name of the skill to load")
                ),
                "required", List.of()
        );
    }

    @Override
    public ToolResult execute(JsonNode input, ToolContext ctx) {
        SkillRegistry reg = ctx.svc == null ? null : ctx.svc.skillRegistry();
        if (reg == null) return ToolResult.error("SkillRegistry not configured");

        String name = input.path("skill").asText("").trim();
        if (name.isEmpty()) return listSkills(reg);

        return reg.get(name)
                .map(this::render)
                .orElseGet(() -> ToolResult.error("Skill not found: " + name + ". Call Skill with no arguments to list available skills."));
    }

    private ToolResult listSkills(SkillRegistry reg) {
        Collection<SkillEntry> all = reg.all();
        if (all.isEmpty()) {
            return ToolResult.ok("(no skills installed in ~/.claude-code-java/skills or ./.claude-code-java/skills)");
        }
        StringBuilder sb = new StringBuilder("Available skills:\n");
        for (SkillEntry e : all) {
            sb.append("- ").append(e.name);
            if (!e.description.isEmpty()) sb.append(" — ").append(e.description);
            sb.append('\n');
        }
        return ToolResult.ok(sb.toString());
    }

    private ToolResult render(SkillEntry e) {
        StringBuilder sb = new StringBuilder();
        sb.append("Skill: ").append(e.name).append('\n');
        sb.append("Base directory: ").append(e.source.getParent()).append('\n');
        if (!e.allowedTools.isEmpty()) {
            sb.append("Declared allowed-tools: ").append(String.join(", ", e.allowedTools)).append('\n');
        }
        sb.append("\n---\n\n");
        sb.append(e.body);
        return ToolResult.ok(sb.toString());
    }
}
