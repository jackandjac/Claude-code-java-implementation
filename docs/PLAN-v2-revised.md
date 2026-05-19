# claude-code-java v2 — REVISED Implementation Plan

This supersedes `PLAN-v2.md`. Changes are driven by `REVIEW-1-plan.md`.

---

## A. Key changes from v1 of the plan

| Original plan | Revised |
|---|---|
| Jupyter (jeromq + ipykernel) for REPL | **JShell** — JDK-bundled Java REPL that exposes tools as methods (matches the spirit of original REPLTool, which is a JS VM exposing tools as functions) |
| Full LSP (hover, def, refs, symbols, diagnostics) | **LSP scope confirmed to match original's operation set** (goToDefinition, findReferences, hover, documentSymbol, diagnostics). We implement only **goToDefinition + hover + diagnostics** in v2; refs/symbols deferred. |
| MCP stdio only | **MCP stdio + minimal SSE** (HTTP POST send + SSE receive). 150 LOC for SSE is worth it for real-world use. |
| 13-field SessionServices god-object | Constructor-inject 1-3 services per tool; SessionServices is the **wiring layer**, not an ambient context |
| AskUserQuestion deadlock hand-waved | **Top-level only**; reject inside subagents with a clear error message |
| Subagent depth 3 | **Subagent depth 2** (justified: deeper = poor decomposition) |
| Brief over full conversation | **Brief takes `text` param**; only summarizes that text |
| `~/.wibey/` paths | **`~/.claude-code-java/`** everywhere |
| SendMessage live injection | **SendMessage = enqueue-on-next-poll**; documented limitation |
| Cron in-memory unstated | **Explicitly in-memory**, gated by env var, documented in README |
| 12 commits planned | One commit per phase, **README updated incrementally** |
| Generic "30-40 tests" | Behavior-specific tests; no count target |

---

## B. Confirmed semantics from original source

### B1. REPLTool is a JavaScript VM with tools as functions

`src/tools/REPLTool/primitiveTools.ts` shows the REPL exposes `FileReadTool, FileWriteTool, FileEditTool, GlobTool, GrepTool, BashTool, NotebookEditTool, AgentTool` as callable primitives inside an isolated VM. The model writes a script that batches tool calls.

**Java port choice: JShell.** JDK 21 ships with `jdk.jshell.JShell`. We expose each tool as a static-method wrapper:

```java
public final class ToolsApi {
    public static String read(String path) { ... }
    public static String read(String path, int offset, int limit) { ... }
    public static String write(String path, String content) { ... }
    public static String bash(String cmd) { ... }
    // ...
}
```

The model writes Java snippets:

```java
String content = ToolsApi.read("/abs/path/foo.java");
String result = ToolsApi.bash("grep -n TODO " + content);
```

`ReplTool.execute(input)` feeds the snippet to JShell, captures stdout + return value, returns text.

Pros: zero new deps, JDK-native, type-safe, sandboxable. Cons: model needs to know Java syntax (it does).

### B2. LSP operation set

From `LSPTool/schemas.ts`: discriminated union by `operation` field. Original supports: `goToDefinition`, `findReferences`, `hover`, `documentSymbol`, plus a few more. **We implement `goToDefinition`, `hover`, `diagnostics`** in v2; the rest return "operation not supported in v2."

### B3. MCP tool name format

Original uses `mcp__<server>__<tool>`. We adopt the same convention so the model's existing patterns work.

### B4. AgentTool spawn API

From file listing: `AgentTool.tsx`, `forkSubagent.ts`, `resumeAgent.ts`, `runAgent.ts`, `loadAgentsDir.ts`. There's a notion of *agent types* loaded from a directory. We support `agentType` parameter; in v2 the only built-in agent type is `general-purpose`. User-defined types via `~/.claude-code-java/agents/*.json` (deferred — not in v2).

---

## C. Revised architecture

### C.1 ToolContext / SessionServices split

```java
// Immutable bundle of services constructed at session start.
public record SessionServices(
        AnthropicClient client,
        ObjectMapper json,
        UserInputProvider userInput,
        ToolRegistry tools,
        TaskRegistry tasks,
        TeamRegistry teams,
        TodoStore todos,
        CronScheduler cron,
        WorktreeManager worktrees,
        SkillRegistry skills,
        McpManager mcp,
        LspManager lsp,
        ReplEngine repl,
        ExecutorService backgroundExecutor
) {}

// Mutable per-session state.
public final class SessionState {
    private final Path cwd;
    private final Set<String> readFiles = new HashSet<>();
    private AppMode mode = AppMode.NORMAL;
    private int agentDepth = 0;
    // ...
}

// Tool-facing facade.
public final class ToolContext {
    public final SessionServices svc;
    public final SessionState state;
    // helpers: markRead, wasRead, cwd(), mode(), depth(), etc.
}
```

Tools that need only `cwd + readFiles` (Read/Write/Edit/Bash/Grep/Glob) still work via ToolContext — minimal disruption.
Tools that need richer services pull from `ctx.svc.<service>()`.

### C.2 ToolKind + plan-mode enforcement

```java
public enum ToolKind { READ_ONLY, MUTATING, META }
```

The Agent runner, before dispatching to a tool:

```java
if (state.mode() == AppMode.PLAN && tool.kind() == ToolKind.MUTATING) {
    return ToolResult.error("Tool " + tool.name() + " is not available in PLAN mode. Exit plan mode first.");
}
```

`META` tools (ExitPlanMode, AgentTool, ToolSearch, AskUserQuestion) run regardless of mode. AskUserQuestion adds its own check for `state.agentDepth() > 0`.

### C.3 Subagent contract

```java
public final class SubAgent {
    public static String run(SessionServices svc, SessionState parentState,
                             String agentType, String prompt, List<Tool> allowedTools) {
        if (parentState.agentDepth() >= 2) throw new ToolException("subagent depth limit (2) reached");
        SessionState childState = parentState.forkChild();   // copies mode (plan-mode inherited)
        Agent child = new Agent(svc, childState, allowedTools, systemFor(agentType));
        return child.sendUserMessage(prompt, NOOP_STREAM, NOOP_TOOL_EVENTS);
    }
}
```

### C.4 Per-tool service injection (no ambient lookup)

Each new tool's constructor receives only what it uses. Example:

```java
public final class TaskCreateTool implements Tool {
    private final TaskRegistry tasks;
    private final SessionServices svc;
    public TaskCreateTool(TaskRegistry tasks, SessionServices svc) { ... }
}
```

`SessionServices` is the wiring hub assembled in `Main.java`. Tools never reach back into a global.

---

## D. Phase plan (revised order)

| Phase | Deliverable | New files (~) | Risk |
|---|---|---|---|
| 1 | Foundation: SessionServices/State, ToolKind, AppMode, ToolRegistry, plan-mode runner check | 6 | Low |
| 2 | Simple tools: Glob, Sleep, Brief, TodoWrite, AskUserQuestion, EnterPlanMode/ExitPlanMode, ToolSearch | 8 | Low |
| 3 | WorktreeManager + EnterWorktree/ExitWorktree | 3 | Low (just shells `git worktree`) |
| 4 | AgentTool + SubAgent + TeamRegistry + TeamCreate/TeamDelete | 5 | Med |
| 5 | TaskRegistry + 6 Task tools + SendMessage | 8 | Med |
| 6 | CronScheduler + 3 cron tools | 5 | Low |
| 7 | SkillRegistry + SkillTool | 3 | Low |
| 8 | NotebookEditTool (do before MCP — simpler) | 2 | Low |
| 9 | MCP: client, manager, transports, 3 tools, dynamic registration | 10 | High |
| 10 | LSP: client, manager, 3 ops, LspTool | 6 | High |
| 11 | REPL: JShell engine + ReplTool | 3 | Med |
| 12 | Wire-up, run smoke tests, README rewrite | — | Low |

Total ~60 new files, ~4500 LOC, plus tests.

---

## E. Testing strategy

Write tests **only for tools where behavior can be verified without external services or models**:

- TodoStore — write/list/state transitions
- TaskRegistry — create, get, list, stop transitions
- CronScheduler — schedule + run with mock clock
- Glob matcher — pattern correctness against a tmp tree
- NotebookEdit — insert/replace/delete with golden ipynb files
- SkillRegistry — frontmatter parsing edge cases
- ToolSearch — name/keyword filtering
- WorktreeManager — exec mocking (verify shell command shape)
- McpClient JSON-RPC framing — request/response over a fake stream
- LspClient framing — same
- ReplEngine — execute "1+1" → "2"; access tools

NO tests for: Agent loop with real API, MCP server end-to-end, LSP server end-to-end, REPL with real JShell side-effects beyond toy snippets.

Each test verifies a behavioral outcome, not a mock invocation count.

---

## F. Dependencies to add

| Dep | Coord | Reason |
|---|---|---|
| cron-utils | `com.cronutils:cron-utils:9.2.1` | Cron expression parsing |

That's the only new one. Jackson, JLine, picocli, logback already present. JShell is JDK-bundled. JGit replaced by shelling out to `git`. jeromq dropped (no Jupyter).

---

## G. README structure (incrementally updated per phase)

```
# claude-code-java
## v2 tool catalog
| Family | Tools | Notes |
|---|---|---|
| File | Read, Write, Edit, Glob | |
| Search | Grep | Java regex |
| Shell | Bash | no sandbox |
| REPL | REPL | JShell-based |
| Planning | EnterPlanMode, ExitPlanMode | mode flag |
| Todos | TodoWrite | in-memory |
| Subagents | Agent, TaskCreate, TaskGet, TaskList, TaskUpdate, TaskStop, TaskOutput, SendMessage | depth ≤ 2 |
| Teams | TeamCreate, TeamDelete | templates |
| Worktrees | EnterWorktree, ExitWorktree | git worktree |
| Cron | CronCreate, CronList, CronDelete | env-gated |
| Q&A | AskUserQuestion | top-level only |
| Skills | Skill | ~/.claude-code-java/skills |
| MCP | ListMcpResources, ReadMcpResource, McpAuth + dynamic mcp__*__* | stdio + SSE |
| LSP | LSP | hover, goToDefinition, diagnostics only |
| Search/meta | ToolSearch, Brief, Sleep | |
| Notebook | NotebookEdit | .ipynb |
```

---

## H. Definition of done (revised)

1. `./gradlew build` passes — compile + tests.
2. `./gradlew installDist` produces a runnable distribution.
3. Each phase committed separately.
4. README documents every tool with one line of behavior.
5. `--help` snapshot in repo (`docs/help-output.txt`).
6. Manual smoke test: `./build/install/claude-code-java/bin/claude-code-java -p "use ToolSearch to list tools matching 'task'"` returns a sensible list (using the real API or a fake-client integration test if no API key).

---

## I. Out-of-scope confirmations

- No HTTP REST endpoint for the agent (no bridge/server mode).
- No persistence (sessions are not resumable across restarts; tasks/cron are in-memory).
- No image/PDF/notebook inputs to the model; only the NotebookEdit tool *manipulates* `.ipynb` files.
- No prompt caching, no extended thinking, no auto-compact.
- No MCP OAuth automation; we print the URL.
- No LSP language server installation.

---

## J. Risk re-assessment after revisions

| Risk | Before | After |
|---|---|---|
| Jupyter complexity | HIGH | RESOLVED (use JShell) |
| LSP scope creep | HIGH | MED (reduced to 3 ops) |
| Subagent deadlock | MED | RESOLVED (top-level only AskUserQuestion) |
| SessionServices god-object | MED | RESOLVED (constructor injection) |
| Cron bill explosion | MED | LOW (env-gated, documented) |
| Scope explosion mid-build | HIGH | MED (phased re-eval still required) |

Remaining serious risks: **MCP SSE transport correctness** (the only protocol implementation likely to surface subtle bugs) and **LSP server lifecycle** (didOpen/didClose timing). We mitigate by writing the JSON-RPC framing once, sharing between MCP and LSP, and using a fake server for tests.
