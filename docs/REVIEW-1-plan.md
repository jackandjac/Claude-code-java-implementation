# Plan Review #1 — third-person critique

**Reviewer stance:** I did not write this plan. I'm reading it cold and looking for the parts that will hurt us at hour 12.

---

## 🔴 Major concerns

### M1. Jupyter REPL is the wrong call for v2.

The plan acknowledges Jupyter is "the heaviest item" and budgets ~400 LOC, but:

- jeromq adds a 600KB native-free dependency.
- HMAC-signed multi-socket protocol with no schema, exclusively documented via Python implementations. Debugging is brutal.
- It's only useful if the user *has* `ipykernel` installed. That's a python ecosystem dep, not Java.
- It blocks 1-2 days alone.

**Original Claude Code's REPL tool is "REPLTool" — it's a stateful Python session via subprocess, not a Jupyter kernel.** I should verify by re-reading `src/tools/REPLTool/` before committing to Jupyter. If REPLTool is just `python -i` with persistent stdin, we're massively overbuilding.

**Recommendation:** read the source first, then decide. If a simple stdio subprocess works, drop jeromq entirely.

### M2. LSP scope is undefined.

"Hover, definition, references, documentSymbol, diagnostics" via a single tool with `op` param is fine as an interface, but:

- Server lifecycle (initialize handshake, didOpen, capability negotiation, shutdown) is ~200 LOC of careful state management.
- Diagnostics are **push notifications**, not request/reply. We'd need a notification loop.
- Per-file `textDocument/didOpen` tracking — when does the tool close documents? Tool calls are stateless, but LSP servers track open docs.

The plan says "send `didOpen` on each tool call" implicitly but doesn't address `didClose`. Without `didClose`, we leak document state. With it, every tool call opens-then-closes the file → diagnostics race the response.

**Recommendation:** make LSP `op = diagnostics_for_file` only in v2 (file path → list of issues). Defer hover/definition/references. Or drop LSP from v2 entirely. The original Claude Code's `LSPTool` is also more limited than the plan suggests — verify scope.

### M3. MCP without OAuth / SSE is half a feature.

Stdio-only MCP works for *local* servers (filesystem MCP, git MCP, etc.). It does **not** work for the Walmart `tech-assistant-mcp` style remote SSE servers that the user actually uses in Wibey.

Two choices:
- Ship stdio-only and document the limitation honestly.
- Add SSE transport (~150 LOC: HTTP POST to send, SSE GET to receive).

The plan picks (a) but doesn't flag the limitation as "this is a v2 reduction." Be explicit in README.

### M4. SessionServices is a god-object renamed.

The plan splits `ToolContext` → `SessionServices` + `SessionState`, but then says `SessionServices` holds **everything**: ToolRegistry, TaskRegistry, TeamRegistry, TodoStore, CronScheduler, WorktreeManager, SkillRegistry, McpManager, LspManager, JupyterKernelManager, UserInputProvider, AnthropicClient, SystemPromptSupplier.

That's 13 fields. We just renamed the god object.

Better: pass *only what the tool needs* via constructor injection. E.g.:
```java
new TaskCreateTool(taskRegistry, anthropicClient, sessionServices);
```

Each tool takes the 1-3 services it cares about. `SessionServices` becomes the wiring hub at construction time, not a runtime ambient context.

**Counter:** dynamic discovery (ToolSearch, AgentTool's tool list) still needs a registry view. So *some* ambient services are OK. But aim for fewer.

### M5. "synchronous subagent" + "blocking REPL" + "AskUserQuestion deadlock" is a known dragon.

The plan hand-waves this with "tool prompts go to terminal directly." But:

- AgentTool runs synchronously inside Agent.sendUserMessage.
- A subagent could call AskUserQuestion.
- AskUserQuestion needs to read from the REPL's input stream.
- The REPL is blocked on `Agent.sendUserMessage` for the parent.

Single-threaded JLine `LineReader` cannot be safely re-entered. If we recursively call `reader.readLine()` from a tool, behavior is undefined.

**Recommendation:** AskUserQuestion is **prohibited inside subagents** (raise a tool error). Top-level only. Document this.

### M6. Cron + API tokens = bill explosion risk.

The plan correctly flags this and gates behind `CLAUDE_CODE_JAVA_ENABLE_CRON=1`, but:

- Persistence is not addressed. Are cron jobs in-memory only? (Probably yes, given the plan says `ScheduledExecutorService`.)
- If in-memory: restarting the CLI loses jobs. Users will be confused.
- If persistent: we now own a config file format, a reload protocol, etc.

**Recommendation:** explicitly state in-memory only in v2. Document loudly. Add `--no-cron` flag.

### M7. SendMessage to a Task is undefined.

"Routes into the TaskRegistry's pending input queue" — but the subagent doesn't poll an input queue. The Agent loop is synchronous (send → receive → tools → repeat). Mid-conversation injection requires either:

- A queue the Agent checks between iterations (intrusive change to the loop).
- Killing and restarting the task with appended context (expensive).
- Just not supporting it (probably right for v2).

**Recommendation:** SendMessage in v2 is *append-on-completion* — it queues a message that gets prepended to the task's continuation when polled via TaskGet. Or drop SendMessage entirely. The plan as written suggests live injection, which we cannot deliver.

---

## 🟡 Moderate concerns

### m1. Schema dynamism

The "lazy schema" trade-off (M2 of plan §1.1) doesn't address the harder case: ToolSearch returns a list of tools that *changes* during a session (MCP servers connect mid-session, dynamic tools register). The model sees the schema only once per turn. So either:

- The tool list passed in each `tools[]` param to the API is the *current* registry snapshot (right answer; plan agrees implicitly).
- Tool schema mutability doesn't matter for the *static* tool descriptions because they're embedded in `system_prompt` + `tools[]` once per turn.

This is fine, but worth being explicit: every API call rebuilds `tools[]` from the current registry. The plan should state that.

### m2. Plan mode enforcement at the runner

The runner-level check is the right design, but: how do we declare "ExitPlanMode is allowed in plan mode"? It's a mutating tool conceptually (changes the mode) but must run in plan mode.

Use `ToolKind.META` and an allowlist: META tools always run regardless of mode. Plan mode allows READ_ONLY + META, denies MUTATING.

### m3. WorktreeManager cleanup on exit

If the CLI crashes, orphaned worktrees pile up. Recovery: on startup, list `.git/worktrees/*` and detect stale ones? Or just document "you may need `git worktree prune` occasionally"? Pick the latter — simpler. Note in README.

### m4. AgentTool depth limit "3" is arbitrary

Why 3? Pick a number with reasoning. Original Claude Code defaults to 1 (no nesting). Recommend: depth = 2 max in v2. Anything deeper is a sign of poor task decomposition.

### m5. Tool kind for AgentTool

AgentTool spawns a child that may mutate. Is AgentTool itself MUTATING or META? It's META (a control-flow tool). Child mutations are governed by the child's own tool runs.

If parent is in PLAN mode, the child must also be in PLAN mode (plan §6, risk #3 — already noted).

### m6. Brief tool — what context does it summarize?

The plan says "current conversation + summary instruction." Does the model see the full history? Then the user is paying for a second full-context call. That's expensive.

Better: Brief summarizes the *last assistant turn* only. Cheap. Single tool round-trip.

Or: Brief is given the explicit text to summarize as a parameter. Even cheaper, more controllable. **Pick this.**

### m7. Skill discovery search paths

`~/.wibey/skills/` is Walmart-specific. We should not hardcode it. Use `~/.claude-code-java/skills/` and `./.claude-code-java/skills/`. Document override via env var `CLAUDE_CODE_JAVA_SKILLS_DIR`.

### m8. Test count "30-40" is suspiciously round

Per the project's test quality rules, we should not chase a number. Define the *behaviors* we test. The plan's enumeration is a good start; we can do more or fewer. Drop the count.

### m9. "Each phase = one commit (12 commits)"

12 squashed commits with multi-hundred-LOC each is hard to review. Prefer smaller commits per file group within a phase. Or one commit per phase is OK *if* the user doesn't care about granularity. Confirm with user before assuming.

### m10. "README updated with the v2 feature matrix" — at the end

Update README **incrementally** per phase, not all at the end. Otherwise it's stale through implementation.

---

## 🟢 Things that look good

- Splitting AppMode enforcement into the runner.
- Subagents inherit parent's plan mode.
- Cron gated behind env var.
- Acknowledging Jupyter risk upfront.
- Phased execution order with explicit re-evaluation point at phase 7.

---

## Summary recommendation

Re-plan with these changes:

1. **Verify original REPLTool implementation before committing to jeromq.** Likely we can ship a stdio subprocess instead.
2. **Reduce LSP scope or cut it entirely.** Diagnostics-only OR defer to v3.
3. **Drop SendMessage** from v2 (cannot deliver real semantics without rewriting the Agent loop). If we keep it, define it as enqueued continuation only.
4. **Constructor-inject services into tools** rather than ambient `SessionServices.get(...)`.
5. **Document MCP stdio-only limitation** prominently.
6. **AskUserQuestion is top-level only.** Reject in subagents.
7. **Brief takes explicit text** to summarize, not full history.
8. **Skill paths under `~/.claude-code-java/`**, not `~/.wibey/`.
9. **In-memory cron**, no persistence, document this.
10. **Subagent depth = 2 max.**

The phased order is fine. Phases 1-7 are high-leverage and low-risk. Phases 8-11 (MCP, NotebookEdit, LSP, Jupyter) carry 80% of the risk for 30% of the user-visible value. Strongly consider deferring LSP and Jupyter to v3.
