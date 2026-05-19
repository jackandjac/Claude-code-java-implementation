package com.anthropic.claudecode.cli;

import com.anthropic.claudecode.agent.Agent;
import com.anthropic.claudecode.agent.SystemPrompt;
import com.anthropic.claudecode.api.AnthropicClient;
import com.anthropic.claudecode.session.SessionServices;
import com.anthropic.claudecode.session.SessionState;
import com.anthropic.claudecode.session.UserInputProvider;
import com.anthropic.claudecode.tools.*;
import com.anthropic.claudecode.tools.agentTool.AgentTool;
import com.anthropic.claudecode.tools.ask.AskUserQuestionTool;
import com.anthropic.claudecode.tools.cron.CronCreateTool;
import com.anthropic.claudecode.tools.cron.CronDeleteTool;
import com.anthropic.claudecode.tools.cron.CronListTool;
import com.anthropic.claudecode.tools.cron.CronScheduler;
import com.anthropic.claudecode.tools.lsp.LspConfigLoader;
import com.anthropic.claudecode.tools.lsp.LspManager;
import com.anthropic.claudecode.tools.lsp.LspTool;
import com.anthropic.claudecode.tools.mcp.ListMcpResourcesTool;
import com.anthropic.claudecode.tools.mcp.McpAuthTool;
import com.anthropic.claudecode.tools.mcp.McpConfigLoader;
import com.anthropic.claudecode.tools.mcp.McpManager;
import com.anthropic.claudecode.tools.mcp.ReadMcpResourceTool;
import com.anthropic.claudecode.tools.notebook.NotebookEditTool;
import com.anthropic.claudecode.tools.plan.EnterPlanModeTool;
import com.anthropic.claudecode.tools.plan.ExitPlanModeTool;
import com.anthropic.claudecode.tools.repl.ReplEngine;
import com.anthropic.claudecode.tools.repl.ReplTool;
import com.anthropic.claudecode.tools.search.ToolSearchTool;
import com.anthropic.claudecode.tools.send.SendMessageTool;
import com.anthropic.claudecode.tools.simple.BriefTool;
import com.anthropic.claudecode.tools.simple.GlobTool;
import com.anthropic.claudecode.tools.simple.SleepTool;
import com.anthropic.claudecode.tools.skill.SkillRegistry;
import com.anthropic.claudecode.tools.skill.SkillTool;
import com.anthropic.claudecode.tools.tasks.TaskCreateTool;
import com.anthropic.claudecode.tools.tasks.TaskGetTool;
import com.anthropic.claudecode.tools.tasks.TaskListTool;
import com.anthropic.claudecode.tools.tasks.TaskOutputTool;
import com.anthropic.claudecode.tools.tasks.TaskRegistry;
import com.anthropic.claudecode.tools.tasks.TaskStopTool;
import com.anthropic.claudecode.tools.tasks.TaskUpdateTool;
import com.anthropic.claudecode.tools.team.TeamCreateTool;
import com.anthropic.claudecode.tools.team.TeamDeleteTool;
import com.anthropic.claudecode.tools.team.TeamRegistry;
import com.anthropic.claudecode.tools.todos.TodoStore;
import com.anthropic.claudecode.tools.todos.TodoWriteTool;
import com.anthropic.claudecode.tools.worktree.EnterWorktreeTool;
import com.anthropic.claudecode.tools.worktree.ExitWorktreeTool;
import com.anthropic.claudecode.tools.worktree.WorktreeManager;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jline.reader.EndOfFileException;
import org.jline.reader.LineReader;
import org.jline.reader.LineReaderBuilder;
import org.jline.reader.UserInterruptException;
import org.jline.terminal.Terminal;
import org.jline.terminal.TerminalBuilder;
import org.jline.utils.AttributedString;
import org.jline.utils.AttributedStyle;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Command(
        name = "claude-code-java",
        mixinStandardHelpOptions = true,
        version = "claude-code-java 0.2.0",
        description = "A Java implementation of Claude Code — interactive AI coding CLI."
)
public final class Main implements Callable<Integer> {

    @Option(names = {"-m", "--model"}, description = "Anthropic model name (default: ${DEFAULT-VALUE})")
    String model = System.getenv().getOrDefault("ANTHROPIC_MODEL", "claude-sonnet-4-5-20250929");

    @Option(names = "--cwd", description = "Working directory (default: current dir)")
    String cwd;

    @Option(names = "-p", description = "One-shot prompt (non-interactive). Prints response and exits.")
    String oneShot;

    public static void main(String[] args) {
        System.exit(new CommandLine(new Main()).execute(args));
    }

    @Override
    public Integer call() throws Exception {
        String apiKey = System.getenv("ANTHROPIC_API_KEY");
        if (apiKey == null || apiKey.isBlank()) {
            System.err.println("ERROR: ANTHROPIC_API_KEY is not set.");
            return 2;
        }

        Path workdir = (cwd == null || cwd.isBlank()) ? Path.of("").toAbsolutePath() : Path.of(cwd).toAbsolutePath();
        AnthropicClient client = new AnthropicClient(apiKey, model);
        ObjectMapper json = new ObjectMapper();
        ExecutorService bg = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "claude-bg");
            t.setDaemon(true);
            return t;
        });

        // Build session services and state first so they are visible to every tool.
        SessionServices svc = SessionServices.builder(client, json, UserInputProvider.NONE, bg).build();
        SessionState state = new SessionState(workdir);
        ToolContext ctx = new ToolContext(svc, state);

        // Wire registries. Each is null-safe; tools that need a service guard via ctx.svc.<getter>().
        TodoStore todos = new TodoStore();
        TeamRegistry teams = new TeamRegistry();
        TaskRegistry tasks = new TaskRegistry(svc, state);
        WorktreeManager worktrees = new WorktreeManager();
        CronScheduler cron = new CronScheduler(svc, state);
        SkillRegistry skills = new SkillRegistry();
        skills.reload(workdir);
        McpManager mcp = new McpManager(json);
        LspManager lsp = new LspManager(json);
        ReplEngine repl = new ReplEngine();

        String sysPrompt = SystemPrompt.defaultPrompt(workdir.toString(), System.getProperty("os.name"));
        svc.setSystemPromptIfAbsent(sysPrompt);

        ToolRegistry registry = new ToolRegistry();
        // File / search / shell
        registry.register(new ReadTool())
                .register(new WriteTool())
                .register(new EditTool())
                .register(new BashTool())
                .register(new GrepTool())
                .register(new GlobTool());
        // Meta / planning / search
        registry.register(new EnterPlanModeTool())
                .register(new ExitPlanModeTool())
                .register(new ToolSearchTool(registry))
                .register(new BriefTool())
                .register(new SleepTool());
        // Todos / Ask / Skill / Notebook
        registry.register(new TodoWriteTool(todos))
                .register(new AskUserQuestionTool())
                .register(new SkillTool())
                .register(new NotebookEditTool());
        // Subagents / Tasks / Send
        registry.register(new AgentTool())
                .register(new TaskCreateTool())
                .register(new TaskGetTool())
                .register(new TaskListTool())
                .register(new TaskUpdateTool())
                .register(new TaskStopTool())
                .register(new TaskOutputTool())
                .register(new SendMessageTool());
        // Teams
        registry.register(new TeamCreateTool(teams))
                .register(new TeamDeleteTool(teams));
        // Worktrees
        registry.register(new EnterWorktreeTool())
                .register(new ExitWorktreeTool());
        // Cron
        registry.register(new CronCreateTool())
                .register(new CronListTool())
                .register(new CronDeleteTool());
        // MCP fixed tools (server-tool adapters are added by mcp.connectAll below).
        registry.register(new ListMcpResourcesTool())
                .register(new ReadMcpResourceTool())
                .register(new McpAuthTool());
        // LSP / REPL
        registry.register(new LspTool())
                .register(new ReplTool());

        // Make registries / managers visible to tools through SessionServices.
        svc.setToolRegistry(registry);
        svc.setTaskRegistry(tasks);
        svc.setTeamRegistry(teams);
        svc.setTodoStore(todos);
        svc.setCronScheduler(cron);
        svc.setWorktreeManager(worktrees);
        svc.setSkillRegistry(skills);
        svc.setMcpManager(mcp);
        svc.setLspManager(lsp);
        svc.setReplEngine(repl);

        // Connect external services (best-effort; failures are reported via *AuthTool / *Tool).
        try {
            mcp.connectAll(new McpConfigLoader(json).load(workdir), registry);
        } catch (Exception e) {
            System.err.println("WARN: MCP startup failure: " + e.getMessage());
        }
        try {
            lsp.startAll(new LspConfigLoader(json).load(workdir), workdir);
        } catch (Exception e) {
            System.err.println("WARN: LSP startup failure: " + e.getMessage());
        }

        Agent agent = new Agent(client, registry, ctx, sysPrompt);

        try {
            if (oneShot != null) {
                return runOneShot(agent, oneShot);
            }
            return runRepl(agent, workdir, svc);
        } finally {
            try { mcp.closeAll(); } catch (Exception ignore) { /* shutdown */ }
            try { lsp.closeAll(); } catch (Exception ignore) { /* shutdown */ }
            try { repl.close(); } catch (Exception ignore) { /* shutdown */ }
        }
    }

    private int runOneShot(Agent agent, String prompt) throws Exception {
        agent.sendUserMessage(prompt, System.out::print, ev -> {});
        System.out.println();
        return 0;
    }

    private int runRepl(Agent agent, Path workdir, SessionServices svc) throws Exception {
        try (Terminal terminal = TerminalBuilder.builder().system(true).build()) {
            LineReader reader = LineReaderBuilder.builder().terminal(terminal).build();
            svc.setUserInput(new JLineUserInputProvider(reader));

            print(terminal, AttributedStyle.DEFAULT.foreground(AttributedStyle.CYAN),
                    "claude-code-java v0.2.0   model=" + model + " cwd=" + workdir);
            print(terminal, AttributedStyle.DEFAULT.faint(),
                    "Type a message. Ctrl-D or /exit to quit.  /reset to clear history.");

            while (true) {
                String line;
                try {
                    line = reader.readLine("» ");
                } catch (UserInterruptException e) {
                    continue;
                } catch (EndOfFileException e) {
                    return 0;
                }
                if (line == null) return 0;
                line = line.trim();
                if (line.isEmpty()) continue;
                if (line.equals("/exit") || line.equals("/quit")) return 0;
                if (line.equals("/reset")) {
                    agent.resetConversation();
                    print(terminal, AttributedStyle.DEFAULT.faint(), "(conversation reset)");
                    continue;
                }

                try {
                    agent.sendUserMessage(line, System.out::print, ev -> {
                        switch (ev) {
                            case Agent.ToolEvent.Started s ->
                                    print(terminal, AttributedStyle.DEFAULT.foreground(AttributedStyle.YELLOW),
                                            "\n[tool:" + s.name() + "] " + abbrev(s.input().toString()));
                            case Agent.ToolEvent.Finished f -> {
                                AttributedStyle style = f.result().isError()
                                        ? AttributedStyle.DEFAULT.foreground(AttributedStyle.RED)
                                        : AttributedStyle.DEFAULT.foreground(AttributedStyle.GREEN);
                                print(terminal, style, "[tool:" + f.name() + " "
                                        + (f.result().isError() ? "✗ " : "✓ ")
                                        + abbrev(f.result().content()) + "]");
                            }
                        }
                    });
                    System.out.println();
                } catch (Exception e) {
                    print(terminal, AttributedStyle.DEFAULT.foreground(AttributedStyle.RED),
                            "ERROR: " + e.getMessage());
                }
            }
        }
    }

    private static void print(Terminal t, AttributedStyle style, String s) {
        t.writer().println(new AttributedString(s, style).toAnsi(t));
        t.flush();
    }

    private static String abbrev(String s) {
        if (s == null) return "";
        String oneLine = s.replace('\n', ' ').replace('\r', ' ');
        return oneLine.length() > 160 ? oneLine.substring(0, 157) + "..." : oneLine;
    }
}
