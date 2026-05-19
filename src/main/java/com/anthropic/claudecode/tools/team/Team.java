package com.anthropic.claudecode.tools.team;

import java.util.List;

/**
 * A team is a named template for spawning subagents. The {@code allowedTools} list restricts
 * which tools the subagent sees; {@code promptAddendum} is appended to the base system prompt.
 */
public record Team(String name, String description, String promptAddendum, List<String> allowedTools) {}
