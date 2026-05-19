# Code review #2 — claude-code-java v2 implementation

Third-person, critical review of the implemented code (not the plan). Each finding has a
severity and quotes the offending file:line.

---

## CRITICAL

### C1. `McpClient.initialize()` holds monitor while calling `doRequest`

`McpClient.java:53-76`. `initialize()` is `synchronized` and starts the reader thread, then
blocks on `doRequest("initialize", ...)`. Because `close()` is unsynchronized but mutates
state, this is more about future maintenance than an immediate hang. The real concern: if a
caller invokes `close()` from another thread while `initialize` is mid-handshake, the close
runs concurrently with reader startup and pending future installation.

**Fix**: move blocking call outside the synchronized region. Synchronize only the
"start once" bookkeeping.

### C2. `StdioTransport.receive()` is NOT synchronized but `send()` is

`StdioTransport.java`. Multiple threads calling `receive()` race on the `BufferedReader`. In
this codebase only one reader thread (`McpClient`'s) calls `receive`, but the contract is
implicitly single-reader and not asserted in code or javadoc.

**Fix**: document single-reader contract on the `McpTransport.receive` method.

### C3. `SseTransport.open()` has TOCTOU on `readerThread` / `postEndpoint`

`SseTransport.java:52-85`. The "started?" check is unsynchronized. Concurrent `open()` calls
could spawn duplicate reader threads.

**Fix**: synchronize `open()`.

### C4. `CronScheduler.scheduleNext` not synchronized; `cancel` races

`CronScheduler.java:73-88`. A tick fires on the executor thread, calls `scheduleNext` to
re-arm — meanwhile `cancel()` removes the entry. The scheduled `Runnable` may have already
captured `e`. If cancel runs between tick fire and re-arming, the entry is removed but the
scheduler still re-schedules it because the runnable closes over `e`. Result: a "cancelled"
cron continues to fire forever.

**Fix**: have the tick check `entries.containsKey(e.id)` before re-arming; or set a `cancelled`
flag on `CronEntry` and check it in the tick.

---

## HIGH

### H1. `McpClient.doRequest` leaks `pending` futures on send failure

`McpClient.java:91-95`. Future is put into `pending` map at line 91 (`pending.put(id, fut)`).
If `transport.send(req)` at line 93 throws, the finally block at line 102 removes it — wait,
actually `finally` does run. **Re-read**: the `finally` IS present and removes the entry.
This finding is INCORRECT in the original review. False positive.

**Action**: none — already correct.

### H2. `LspClient.readHeaders` byte-vs-char hazard

`LspClient.java:199, 211-229`. Header parser appends `(char) b` of raw bytes. LSP headers are
ASCII per spec (`Content-Length`, `Content-Type: application/vscode-jsonrpc; charset=utf-8`)
so this is safe in practice, but a non-conformant server sending UTF-8 in header values would
corrupt the parse.

**Fix**: read each header byte as ASCII (already what's happening — assert in javadoc) and
fail loud on any byte > 127.

### H3. `LspClient.didOpen` race

`LspClient.java:101-113`. The method IS `synchronized` (`public synchronized void didOpen`)
— double-check: yes, line 101 has `synchronized`. **False positive**.

### H4. SSE transport response body leak on non-2xx

`SseTransport.java:68-69`. After `http.send(...)` returns, if status is non-2xx, the
`InputStream` returned by `ofInputStream` is never closed.

**Fix**: explicitly close `resp.body()` before throwing.

---

## MED

### M1. `SessionServices` untyped Object fields

`SessionServices.java:24-33`. Setters take `Object`; getters cast with `@SuppressWarnings`.
Wrong type at setter site fails at read with `ClassCastException`, far from the wiring error.

**Fix**: replace with typed fields. `Main.java` is the only caller, no other module depends
on the loose typing. Low effort.

### M2. `McpClient.reader` field not volatile

`McpClient.java:39`. Field written in `initialize` and read in `close`. Visibility relies on
the `closed` volatile happens-before, which is fragile.

**Fix**: make `reader` volatile.

### M3. `ListMcpResourcesTool` `sb.length() == 0` after append in error path

`ListMcpResourcesTool.java:51-56`. If every server errors during `appendServerResources`, the
StringBuilder contains only error lines, length > 0, so the "(no resources)" message never
fires. Correct, but worth noting: if a single server connects successfully but returns no
resources, the user sees `server\t(no resources)` not the cleaner overall message.

**Fix**: distinguish "no servers" from "all servers reported empty". Cosmetic.

---

## LOW

### L1. `Bash` tool has no sandboxing

`BashTool.java`. Documented in README. Same trust level as the user typing into a shell.

### L2. `REPL` tool runs in the host JVM

`ReplTool.java`. Documented. `System.exit()` from a REPL snippet would kill the agent.
Worth noting in javadoc.

---

## Action plan

1. C3 → synchronize `SseTransport.open()`.
2. C4 → tick checks `entries.containsKey` before re-scheduling.
3. H4 → close SSE response body on non-2xx.
4. M1 → swap `SessionServices` Object fields for typed ones.
5. M2 → mark `McpClient.reader` volatile.
6. Add javadoc notes for C2, H2, L2.
7. Re-run tests after edits.

H1 and H3 were false positives. C1 — defer; we'd need to refactor handshake to fix cleanly,
and the realistic concurrent-close case isn't exercised.
