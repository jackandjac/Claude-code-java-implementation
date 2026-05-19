# claude-code-java

A Java port of the agent loop from [Claude Code](https://github.com/anthropics/claude-code).

v2 ships a working subset of the full tool catalog: file ops, search, shell, planning, todos,
subagents, background tasks, teams, worktrees, cron, skills, MCP, LSP, REPL via JShell, and
the meta tools (Glob, ToolSearch, Brief, Sleep, AskUserQuestion).

## Build & run

Requirements: JDK 21+.

```bash
export ANTHROPIC_API_KEY=sk-ant-...
./gradlew installDist
./build/install/claude-code-java/bin/claude-code-java
```

One-shot:

```bash
./gradlew run --args="-p 'use ToolSearch to find tools whose name contains task'"
```

Options:

```
-m, --model <name>     Anthropic model (default: claude-sonnet-4-5-20250929)
    --cwd <path>       Working directory (default: pwd)
-p <prompt>            One-shot mode: run prompt and exit
```

## Verify it works

No-API smoke test (boots wiring, prints usage, exits — does not call Anthropic):

```bash
./gradlew run --args="--help"
```

Unit suite:

```bash
./gradlew test --rerun
```

One-shot, exercises `Glob`:

```bash
./build/install/claude-code-java/bin/claude-code-java \
  -p "list every markdown file under this repo using Glob with pattern **/*.md"
```

REPL — try these prompts to hit different tool families:

- `read README.md and summarize the v2 limitations section` → `Read`
- `use Grep to find every class that implements Tool` → `Grep`
- `use ToolSearch to find tools whose name contains task` → `ToolSearch`
- `/reset` clears history; `/exit` quits

Cron is gated behind an env var to prevent accidental token spend on a runaway schedule:

```bash
CLAUDE_CODE_JAVA_ENABLE_CRON=1 ./build/install/claude-code-java/bin/claude-code-java
# then: "create a cron that runs every minute with prompt 'say hi', list crons, then delete it"
```

## v2 tool catalog

| Family       | Tools                                                                                            | Notes                                                                          |
|--------------|--------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------|
| File         | `Read`, `Write`, `Edit`, `Glob`                                                                  | absolute paths; Read-before-Edit                                               |
| Search       | `Grep`                                                                                           | Java regex, no ripgrep dependency                                              |
| Shell        | `Bash`                                                                                           | no sandbox — same trust as the user                                            |
| REPL         | `REPL`                                                                                           | JShell-backed; state persists across calls                                     |
| Planning     | `EnterPlanMode`, `ExitPlanMode`                                                                  | flips a session flag; `MUTATING` tools blocked while planning                  |
| Todos        | `TodoWrite`                                                                                      | full-replace list, at most one `in_progress`                                   |
| Subagents    | `Agent`, `TaskCreate`, `TaskGet`, `TaskList`, `TaskUpdate`, `TaskStop`, `TaskOutput`, `SendMessage` | depth capped at 2; tasks run on a background executor                          |
| Teams        | `TeamCreate`, `TeamDelete`                                                                       | named subagent templates with promptAddendum + tool allowlist                  |
| Worktrees    | `EnterWorktree`, `ExitWorktree`                                                                  | shells out to `git worktree`                                                   |
| Cron         | `CronCreate`, `CronList`, `CronDelete`                                                           | env-gated (`CLAUDE_CODE_JAVA_ENABLE_CRON=1`); in-memory                        |
| Q&A          | `AskUserQuestion`                                                                                | top-level session only (rejected inside subagents)                             |
| Skills       | `Skill`                                                                                          | loads `~/.claude-code-java/skills/<name>/SKILL.md`                             |
| MCP          | `ListMcpResourcesTool`, `ReadMcpResourceTool`, `McpAuthTool` + dynamic `mcp__<server>__<tool>`    | stdio + minimal SSE; configure in `~/.claude-code-java/mcp.json` or `.mcp.json` |
| LSP          | `LSP`                                                                                            | `hover` / `goToDefinition` / `diagnostics`; configure in `.lsp.json`           |
| Search/meta  | `ToolSearch`, `Brief`, `Sleep`                                                                   |                                                                                |
| Notebook     | `NotebookEdit`                                                                                   | `.ipynb` cell insert/replace/delete                                            |

## REPL keys

- type a prompt, press Enter
- `/reset` clears conversation history
- `/exit` or Ctrl-D quits

## Architecture

```
cli.Main                              — picocli entry; builds services, wires tools, runs REPL
  └─ session.SessionServices          — wiring hub (client, json, registries, executors)
  └─ session.SessionState             — mutable per-session state (cwd, mode, agent depth)
  └─ agent.Agent                      — tool-use loop with plan-mode + depth enforcement
       ├─ api.AnthropicClient         — SSE streaming over java.net.http
       └─ tools.ToolRegistry          — mutable map; MCP tools are added at startup
            ├─ file/search/shell tools
            ├─ tools.tasks.TaskRegistry  — background SubAgent runs
            ├─ tools.team.TeamRegistry
            ├─ tools.todos.TodoStore
            ├─ tools.cron.CronScheduler  — env-gated Quartz scheduler
            ├─ tools.skill.SkillRegistry
            ├─ tools.mcp.McpManager      — stdio + SSE clients; dynamic tool registration
            ├─ tools.lsp.LspManager      — Content-Length-framed JSON-RPC
            └─ tools.repl.ReplEngine     — JShell session
```

### Plan-mode enforcement

Every tool declares a `ToolKind` (`READ_ONLY`, `MUTATING`, `META`). The agent runner refuses
`MUTATING` tools whenever the session is in `AppMode.PLAN`. `EnterPlanMode` and `ExitPlanMode`
flip the flag. Subagents inherit the parent's mode.

### Subagents and depth limit

`SubAgent.run` forks a child `SessionState`, builds a child `ToolRegistry` from the caller's
allowlist, and runs a fresh `Agent`. Depth is capped at 2 — nesting deeper indicates poor
decomposition and risks runaway token spend.

### MCP

`McpConfigLoader` reads `~/.claude-code-java/mcp.json` and `<cwd>/.mcp.json`. Each declared
server is opened (stdio subprocess or SSE HTTP endpoint), receives the JSON-RPC `initialize`
handshake, and has its `tools/list` results registered as `mcp__<server>__<tool>` entries in
the local `ToolRegistry`. Failures are surfaced via `McpAuthTool`. OAuth is not automated —
supply tokens via `headers` in the config.

### LSP

`LspConfigLoader` reads `~/.claude-code-java/lsp.json` and `<cwd>/.lsp.json`. Servers are
launched and the `LspTool` routes a file to the right server by extension. v2 implements
`textDocument/hover`, `textDocument/definition`, and reads cached diagnostics.

### REPL

Java's bundled `jdk.jshell.JShell` provides a persistent Java REPL. The `REPL` tool feeds
snippets, captures stdout, and returns evaluated values. This is not sandboxed.

## Configuration files

```
~/.claude-code-java/
  skills/<name>/SKILL.md     # Markdown skill with optional YAML frontmatter
  mcp.json                   # global MCP servers
  lsp.json                   # global LSP servers
<cwd>/
  .mcp.json                  # project-local MCP servers
  .lsp.json                  # project-local LSP servers
  .claude-code-java/skills/  # project-local skills
```

## v2 limitations

- No persistence: tasks, cron entries, teams, and skills are in-memory; restarting loses them
  (skills are reloaded from disk on startup).
- MCP OAuth not implemented; supply pre-fetched tokens via the `headers` map.
- LSP supports only hover, goToDefinition, and diagnostics (no refs/symbols/rename in v2).
- REPL is not sandboxed — same trust level as `Bash`.
- `SendMessage` is enqueue-only; running tasks do not see live injections until they poll.
- No HTTP server / bridge mode, no image/PDF inputs to the model, no extended thinking.

## License

Source-available for educational use. The original Claude Code source is proprietary to
Anthropic; this port is an independent reimplementation of the public API contract.
