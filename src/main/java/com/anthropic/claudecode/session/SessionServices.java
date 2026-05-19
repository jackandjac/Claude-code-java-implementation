package com.anthropic.claudecode.session;

import com.anthropic.claudecode.api.AnthropicClient;
import com.anthropic.claudecode.tools.ToolRegistry;
import com.anthropic.claudecode.tools.cron.CronScheduler;
import com.anthropic.claudecode.tools.lsp.LspManager;
import com.anthropic.claudecode.tools.mcp.McpManager;
import com.anthropic.claudecode.tools.repl.ReplEngine;
import com.anthropic.claudecode.tools.skill.SkillRegistry;
import com.anthropic.claudecode.tools.tasks.TaskRegistry;
import com.anthropic.claudecode.tools.team.TeamRegistry;
import com.anthropic.claudecode.tools.todos.TodoStore;
import com.anthropic.claudecode.tools.worktree.WorktreeManager;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.concurrent.ExecutorService;

/**
 * Wiring hub for shared services. Constructed once at session start and passed
 * to tools that need richer collaborators (TaskRegistry, McpManager, etc.).
 *
 * <p>Component services are nullable so tools can be wired piecewise (e.g. for tests
 * or constrained sessions). Tools must null-check before using optional services.
 *
 * <p>Fields are typed (not {@code Object}) so wiring errors fail at compile time
 * rather than at first read.
 */
public final class SessionServices {

    public final AnthropicClient client;
    public final ObjectMapper json;
    public volatile UserInputProvider userInput;
    public final ExecutorService backgroundExecutor;

    // Tool-family registries (populated later in wire-up).
    private volatile ToolRegistry toolRegistry;
    private volatile TaskRegistry taskRegistry;
    private volatile TeamRegistry teamRegistry;
    private volatile TodoStore todoStore;
    private volatile CronScheduler cronScheduler;
    private volatile WorktreeManager worktreeManager;
    private volatile SkillRegistry skillRegistry;
    private volatile McpManager mcpManager;
    private volatile LspManager lspManager;
    private volatile ReplEngine replEngine;
    private volatile String systemPrompt;

    private SessionServices(AnthropicClient client, ObjectMapper json,
                            UserInputProvider userInput, ExecutorService backgroundExecutor) {
        this.client = client;
        this.json = json;
        this.userInput = userInput;
        this.backgroundExecutor = backgroundExecutor;
    }

    public static Builder builder(AnthropicClient client, ObjectMapper json,
                                  UserInputProvider userInput, ExecutorService backgroundExecutor) {
        return new Builder(new SessionServices(client, json, userInput, backgroundExecutor));
    }

    public ToolRegistry toolRegistry() { return toolRegistry; }
    public TaskRegistry taskRegistry() { return taskRegistry; }
    public TeamRegistry teamRegistry() { return teamRegistry; }
    public TodoStore todoStore() { return todoStore; }
    public CronScheduler cronScheduler() { return cronScheduler; }
    public WorktreeManager worktreeManager() { return worktreeManager; }
    public SkillRegistry skillRegistry() { return skillRegistry; }
    public McpManager mcpManager() { return mcpManager; }
    public LspManager lspManager() { return lspManager; }
    public ReplEngine replEngine() { return replEngine; }
    public String systemPrompt() { return systemPrompt; }

    /** Swap the user-input provider after construction (REPL wires JLine in late). */
    public void setUserInput(UserInputProvider provider) { this.userInput = provider; }

    /** Sets the system prompt only if none has been recorded yet. */
    public synchronized void setSystemPromptIfAbsent(String prompt) {
        if (this.systemPrompt == null || this.systemPrompt.isEmpty()) this.systemPrompt = prompt;
    }

    // Post-construction registry setters used by Main.java's wire-up. Each may be called once.
    public void setToolRegistry(ToolRegistry v) { this.toolRegistry = v; }
    public void setTaskRegistry(TaskRegistry v) { this.taskRegistry = v; }
    public void setTeamRegistry(TeamRegistry v) { this.teamRegistry = v; }
    public void setTodoStore(TodoStore v) { this.todoStore = v; }
    public void setCronScheduler(CronScheduler v) { this.cronScheduler = v; }
    public void setWorktreeManager(WorktreeManager v) { this.worktreeManager = v; }
    public void setSkillRegistry(SkillRegistry v) { this.skillRegistry = v; }
    public void setMcpManager(McpManager v) { this.mcpManager = v; }
    public void setLspManager(LspManager v) { this.lspManager = v; }
    public void setReplEngine(ReplEngine v) { this.replEngine = v; }

    public static final class Builder {
        private final SessionServices inst;
        private Builder(SessionServices i) { this.inst = i; }
        public Builder toolRegistry(ToolRegistry v) { inst.toolRegistry = v; return this; }
        public Builder taskRegistry(TaskRegistry v) { inst.taskRegistry = v; return this; }
        public Builder teamRegistry(TeamRegistry v) { inst.teamRegistry = v; return this; }
        public Builder todoStore(TodoStore v) { inst.todoStore = v; return this; }
        public Builder cronScheduler(CronScheduler v) { inst.cronScheduler = v; return this; }
        public Builder worktreeManager(WorktreeManager v) { inst.worktreeManager = v; return this; }
        public Builder skillRegistry(SkillRegistry v) { inst.skillRegistry = v; return this; }
        public Builder mcpManager(McpManager v) { inst.mcpManager = v; return this; }
        public Builder lspManager(LspManager v) { inst.lspManager = v; return this; }
        public Builder replEngine(ReplEngine v) { inst.replEngine = v; return this; }
        public Builder systemPrompt(String v) { inst.systemPrompt = v; return this; }
        public Builder userInput(UserInputProvider v) { inst.userInput = v; return this; }
        public SessionServices build() { return inst; }
    }
}
