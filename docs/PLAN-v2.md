# claude-code-java v2 — Implementation Plan

**Scope:** Add the following tool families to the v1 scaffold:

- **Agent** (subagent spawning)
- **Task** family: TaskCreate, TaskGet, TaskList, TaskUpdate, TaskStop, TaskOutput (6)
- **Team** family: TeamCreate, TeamDelete (2)
- **AskUserQuestion**
- **TodoWrite**
- **EnterPlanMode**, **ExitPlanMode**
- **EnterWorktree**, **ExitWorktree**
- **Glob**
- **LSP**
- **REPL** (Python/Jupyter)
- **NotebookEdit**
- **MCP** family: ListMcpResources, ReadMcpResource (we'll call these McpListResources / McpReadResource), McpAuth, plus a generic Mcp tool-forwarding mechanism
- **Skill**
- **ToolSearch**
- **ScheduleCron** (CronCreate / CronList / CronDelete — 3 tools)
- **SendMessage**
- **Sleep**
- **Brief**

**Non-goals:**
- Replicating Anthropic's exact text for tool descriptions (we write our own; the model still understands intent).
- Visual UI fidelity. The REPL stays text-only.
- 1:1 internal API. Java-idiomatic equivalents are fine.

---

## 1. Architectural shifts required

### 1.1 Tool input schema becomes lazy

Several tools (ToolSearch, McpAuth) need to enumerate the **current** tool registry. The v1 `Tool` interface returns a static schema. We promote `inputSchema()` to take a `ToolContext` — but that's invasive across all existing tools.

**Alternative (chosen):** add a parallel `dynamicDescription(ToolContext)` that defaults to `description()`. Only ToolSearch overrides it. Schemas stay static. Cleaner.

### 1.2 ToolContext gains many fields

v1 had: `cwd`, `readFiles`. v2 needs:

- `AppMode` (NORMAL / PLAN)
- `ToolRegistry` (for ToolSearch, Agent's subagent, McpManager)
- `TaskRegistry` (in-memory task store)
- `TeamRegistry`
- `TodoStore`
- `CronScheduler`
- `WorktreeManager`
- `SkillRegistry`
- `McpManager`
- `LspManager`
- `JupyterKernelManager`
- `UserInputProvider` (for AskUserQuestion — needs callback to REPL)
- `AnthropicClient` reference (for Agent / Brief — subagent invocations)
- `SystemPromptSupplier` (so subagents inherit base prompt)

This is a god-object risk. Mitigation: split into `SessionServices` (immutable, injected) and `SessionState` (mutable, per-session). `ToolContext` becomes a thin façade exposing both.

### 1.3 Plan mode constrains tool execution

When `AppMode == PLAN`, the runner must refuse tools that mutate. Add a `Tool.kind()` returning `READ_ONLY | MUTATING | META`. `Agent` (runner) inspects the mode and rejects mutating tools with a synthetic error message in PLAN mode — *without* calling the API again.

Decision: enforce at the runner, not in each tool. Single point of policy.

### 1.4 Subagent spawning

`AgentTool` needs to spin up a fresh `Agent` instance with:
- inherited `SessionServices`
- a NEW conversation history (subagents are isolated)
- a subset of the parent tool list (no Agent-of-Agent unless `agentType` allows; configurable)
- its own system prompt addendum
- a return value = the subagent's final assistant text

Subagents are **synchronous** by default — the parent tool call blocks until the child returns its summary. (The CLI policy from Wibey: never use background subagents.) Async variant comes via the `Task` family.

### 1.5 Task family = async subagent

Tasks wrap an async subagent invocation. We need:
- `TaskCreate` — kicks off an `Agent` on a `CompletableFuture`, returns task id
- `TaskGet` — status + result if done
- `TaskList` — enumerate tasks
- `TaskUpdate` — update metadata (name, description) — *not* the prompt mid-flight
- `TaskStop` — cancel the future
- `TaskOutput` — stream/poll partial output

`TaskRegistry` holds `Map<TaskId, TaskRecord>` where `TaskRecord = { id, name, prompt, status, future, partialOutput, finalResult, error }`.

Concurrency: single `ExecutorService` with bounded thread pool (default 4). Tasks share the parent `AnthropicClient`.

### 1.6 Team

A "team" = a named bundle of `(agentType, systemPromptAddendum, allowedTools)`. `TeamCreate` registers; `TeamDelete` removes; `AgentTool` accepts `team` parameter that picks a registered team's settings.

In the original Claude Code, teams are richer (shared memory, message-passing). v2 keeps it minimal: teams are *templates* for spawning agents.

### 1.7 Worktrees

Real `git worktree` integration. `EnterWorktree` runs `git worktree add` to a temp path, returns the path. `ExitWorktree` runs `git worktree remove`. State held in `WorktreeManager`.

Tool execution inside a worktree happens via an explicit `cwd` argument when the model calls Read/Write/Bash — *not* by mutating the global cwd. (Mutating global cwd from a tool is hostile to concurrent tasks.)

### 1.8 Cron

`ScheduledExecutorService` + a `CronEntry { id, expression, command, nextRun, lastRun }`. Cron parsing: use `cron-utils` (Maven Central) or write a minimal `m h dom mon dow` parser. We pick `cron-utils:9.2.1` — battle-tested, small.

Cron jobs execute by running a *prompt* through a fresh `Agent`. (Same pattern as Task.)

### 1.9 MCP

This is the heaviest item. The MCP protocol over stdio is well-defined (JSON-RPC 2.0 + initialize/tools/list/tools/call/resources/list/resources/read). We implement:

- `McpServerSpec` — describes how to launch a server (command, args, env)
- `McpClient` — JSON-RPC client over a Process's stdio
- `McpManager` — owns N clients
- Discovery: load `~/.wibey/mcp/*.json` or `./.wibey/mcp/*.json`
- Each connected server's tools are **dynamically registered** as `Tool` instances named `mcp__<server>__<tool>`
- `McpListResources` / `McpReadResource` — forwarded to the chosen server
- `McpAuth` — for now only OAuth-via-URL display (we open the URL via Bash on user's behalf)
- No SSE/HTTP MCP transport in v2 (stdio only)

OAuth flow complexity: we display the URL and stop. User completes the flow externally. Re-running the tool detects the new token.

### 1.10 LSP

JSON-RPC over stdio to a language server. We implement:

- `LspServerSpec { language, command, args }`
- `LspClient` — JSON-RPC framing (`Content-Length:` headers + JSON body)
- `LspManager` — language → client map; lazy-starts servers
- The `Lsp` tool exposes `hover`, `definition`, `references`, `documentSymbol`, `diagnostics` operations via a single tool with an `op` parameter

Default server registry: maps `.java` → `jdtls`, `.py` → `pylsp`, `.ts/.tsx` → `typescript-language-server`. If not installed, return a helpful error.

### 1.11 REPL (Python/Jupyter)

Jupyter wire protocol uses ZeroMQ + 5 sockets (shell, iopub, stdin, control, heartbeat). That is **heavy**. Adding `jeromq` (pure-Java ZMQ) is OK, but the kernel-discovery, key-signing (HMAC SHA256 over messages), and async message ordering are nontrivial.

Decision: **simplify to `jupyter_client`-equivalent v0**:
- Launch `python -m ipykernel` with a connection file we generate
- Connect via `jeromq`
- Sign messages with HMAC
- Support `execute_request` / `execute_reply` / `iopub stream` only
- No display_data rendering; capture text stream

That's ~400 LOC. Doable.

Fallback if `ipykernel` not installed: detect, return error pointing to install command. We do NOT attempt to install on the user's behalf.

### 1.12 NotebookEdit

Operate on `.ipynb` JSON. Use Jackson. Operations: replace cell, insert cell, delete cell. Validate cell types (code/markdown/raw). No execution side effects (REPL tool handles execution).

### 1.13 Skill

A skill = directory with `SKILL.md` (frontmatter: name, description, license) + assets. `SkillRegistry` discovers skills from `~/.wibey/skills/` and `./.wibey/skills/`. The `Skill` tool has two ops:
- `list` — return available skills
- `invoke` — return the skill's prompt body for the model to act on

No auto-invocation/auto-triggering. Explicit only.

### 1.14 ToolSearch

Lists registered tools optionally filtered by keyword. Returns name + description. Two ops:
- query string
- `select:Name1,Name2` — return only these

### 1.15 AskUserQuestion

Needs a synchronous bridge from a tool back to the REPL's input loop. We add a `UserInputProvider` interface; the REPL's implementation prints the question and reads a line. In one-shot (`-p`) mode this tool errors with "no interactive user available."

### 1.16 Brief

Calls the model with the *current* conversation + a "produce a one-paragraph summary" instruction, returns text. No new infrastructure beyond a second `AnthropicClient.createMessage` call.

### 1.17 Sleep

`Thread.sleep` with a max cap (60s). Returns elapsed.

### 1.18 SendMessage

Sends a message to a running Task (or, if we add it, an Agent's child). Routes into the `TaskRegistry`'s pending input queue. v2 supports SendMessage to tasks only.

### 1.19 TodoWrite

Replaces the v1 absence. `TodoStore` holds `List<TodoItem>` where item = `{content, activeForm, status: pending|in_progress|completed}`. Tool writes new list (full replace, as in the original). Renders via JLine on every write.

---

## 2. Package layout (v2)

```
com.anthropic.claudecode
├── api/                   (unchanged)
├── agent/
│   ├── Agent.java         (existing — modified to honor plan mode & subagent ctor)
│   ├── SubAgent.java      (thin spawn helper)
│   ├── SystemPrompt.java  (existing)
│   └── AppMode.java
├── tools/
│   ├── Tool.java          (existing — adds kind())
│   ├── ToolKind.java
│   ├── ToolContext.java   (existing — augmented)
│   ├── ToolResult.java    (existing)
│   ├── ToolRegistry.java
│   ├── core/              (Read, Write, Edit, Bash, Grep, Glob)
│   ├── plan/              (EnterPlanMode, ExitPlanMode)
│   ├── todos/             (TodoWrite + TodoStore)
│   ├── ask/               (AskUserQuestion + UserInputProvider)
│   ├── tasks/             (TaskCreate/Get/List/Update/Stop/Output + TaskRegistry)
│   ├── team/              (TeamCreate/Delete + TeamRegistry)
│   ├── agentTool/         (AgentTool — spawns subagent)
│   ├── worktree/          (Enter/ExitWorktree + WorktreeManager)
│   ├── cron/              (CronCreate/List/Delete + CronScheduler)
│   ├── search/            (ToolSearch)
│   ├── sleep/             (SleepTool)
│   ├── brief/             (BriefTool)
│   ├── send/              (SendMessageTool)
│   ├── mcp/               (McpManager, McpClient, McpListResources, McpReadResource, McpAuth + dynamic mcp__* tools)
│   ├── lsp/               (LspManager, LspClient, LspTool)
│   ├── repl/              (JupyterKernel, KernelLauncher, ReplTool)
│   ├── notebook/          (NotebookEditTool)
│   └── skill/             (SkillRegistry, SkillTool)
├── cli/Main.java          (existing — wires the bigger context)
└── session/
    ├── SessionServices.java
    └── SessionState.java
```

That's **~50 new Java files**, roughly 3000-5000 LOC.

---

## 3. Dependencies to add

| Dep | Why |
|---|---|
| `org.zeromq:jeromq:0.6.0` | Jupyter kernel transport |
| `com.cronutils:cron-utils:9.2.1` | Cron expression parsing |
| `org.eclipse.jgit:org.eclipse.jgit:6.10.0.202406032230-r` | Programmatic git worktree (or shell out to `git`) |

Decision on JGit: shell out to `git` instead. Worktrees via JGit's API are awkward; `git worktree add/remove` via Bash is one line. Skip JGit.

Final additions: **jeromq + cron-utils**. (Jackson, JLine, picocli already present.)

---

## 4. Execution order (implementation phases)

1. **Foundation** — refactor ToolContext → SessionServices/SessionState; add ToolKind; ToolRegistry; AppMode wiring in Agent runner.
2. **Easy tools** — Glob, Sleep, Brief, AskUserQuestion, EnterPlanMode/ExitPlanMode, TodoWrite, ToolSearch.
3. **Worktrees** — WorktreeManager + Enter/ExitWorktree tools.
4. **Subagents** — AgentTool + Team registry + Team tools.
5. **Tasks** — TaskRegistry, executor, 6 Task tools, SendMessage.
6. **Cron** — CronScheduler + 3 Cron tools.
7. **Skill** — SkillRegistry + SkillTool.
8. **MCP** — JSON-RPC client over stdio, manager, dynamic tool registration, 3 MCP tools.
9. **NotebookEdit** — Jackson-based cell ops.
10. **LSP** — JSON-RPC client, basic ops, LspTool.
11. **Jupyter REPL** — kernel launcher, ZMQ wiring, execute_request/reply, ReplTool.
12. **Wire-up + testing** — register every tool in Main, run smoke tests.

---

## 5. Testing strategy

- **Unit tests** for: TodoStore, TaskRegistry, CronScheduler, Glob matcher, NotebookEdit cell ops, Skill frontmatter parser, ToolSearch filter.
- **Integration tests** for: AgentTool subagent spawn (mocked AnthropicClient), Task lifecycle (create → poll → done), Worktree create/exit.
- **No live API tests** — all model-calling code uses a stub client.
- **MCP/LSP/Jupyter** — write contract-level tests against a fake JSON-RPC server we control (Java-side).

Target: ~30-40 tests. Keep them focused on behavior (per project test quality rules).

---

## 6. Risks & open questions

### Risk: scope explodes mid-implementation
Mitigation: deliver phases 1-7 first (covers most user-visible value), then re-evaluate before MCP/LSP/Jupyter — those three account for ~50% of the work.

### Risk: subagent recursion
Without a depth limit, a subagent could spawn another subagent, etc. Mitigation: track `agentDepth` in SessionState, cap at 3.

### Risk: Plan mode bypass
If `AgentTool` spawns a subagent and the subagent is *not* in plan mode, mutations leak. Mitigation: subagents inherit parent `AppMode`.

### Risk: Jupyter HMAC signing bugs
Wire-protocol mistakes are silent (kernel ignores messages). Mitigation: verify against a real `ipykernel` end-to-end before considering done.

### Risk: Cron jobs running model calls in background
We will be spending API tokens automatically. Mitigation: cron is OFF by default; user must enable via env var `CLAUDE_CODE_JAVA_ENABLE_CRON=1`. Document loudly.

### Risk: AskUserQuestion deadlock
If the REPL is busy rendering streamed text and a tool blocks on `readLine`, we'd deadlock. Mitigation: REPL renders to a Writer separate from the input stream; tool prompts go to terminal directly.

### Open question: where do MCP server configs come from?
Choices: (a) `~/.claude-code-java/mcp.json`, (b) `~/.wibey/mcp/`, (c) env var pointing to a config file. Pick: **(c) `CLAUDE_CODE_JAVA_MCP_CONFIG` env var → JSON file path**, fallback to `~/.claude-code-java/mcp.json`. Simpler than directory scanning.

### Open question: LSP server installation
We do not install language servers. If `jdtls` / `pylsp` / `typescript-language-server` aren't on `PATH`, the LSP tool returns a clear error with install instructions. User installs themselves.

---

## 7. Definition of done

- All listed tools compile and pass `./gradlew build`.
- Each tool family has at least one happy-path test that doesn't require external services.
- MCP/LSP/Jupyter have a smoke-test mode that detects missing dependencies and returns a clear error.
- README updated with the v2 feature matrix.
- `./gradlew installDist` produces a runnable distribution.
- A manual `--help` snapshot shows new flags (if any are added).
- Git: each phase = one commit (12 commits total).
