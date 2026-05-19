package com.anthropic.claudecode.agent;

import com.anthropic.claudecode.session.SessionServices;
import com.anthropic.claudecode.session.SessionState;
import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolRegistry;

import java.util.List;
import java.util.function.Consumer;

/**
 * Spawns a fresh {@link Agent} as a child of a parent session. The child gets a forked
 * {@link SessionState} (mode inherited, depth+1), an isolated conversation history, and a
 * caller-restricted tool registry.
 *
 * <p>Subagent depth is hard-capped to 2: nesting beyond that suggests poor task decomposition
 * and risks runaway costs. The cap is enforced by {@link SessionState#agentDepth()}.
 */
public final class SubAgent {

    /** Max nested depth (parent=0, child=1, grandchild=2 is rejected). */
    public static final int MAX_DEPTH = 2;

    private SubAgent() {}

    public static String run(SessionServices svc,
                             SessionState parentState,
                             String systemPrompt,
                             List<Tool> allowedTools,
                             String userPrompt,
                             Consumer<String> onStreamText,
                             Consumer<Agent.ToolEvent> onToolEvent) throws Exception {
        if (parentState.agentDepth() >= MAX_DEPTH) {
            throw new IllegalStateException(
                    "subagent depth limit (" + MAX_DEPTH + ") reached — cannot spawn another subagent");
        }
        SessionState childState = parentState.forkChild();
        ToolRegistry childReg = new ToolRegistry();
        for (Tool t : allowedTools) childReg.register(t);
        ToolContext childCtx = new ToolContext(svc, childState);
        Agent child = new Agent(svc.client, childReg, childCtx, systemPrompt);
        return child.sendUserMessage(userPrompt, onStreamText, onToolEvent);
    }
}
