package com.anthropic.claudecode.tools;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Mutable registry of tools available in the current session.
 *
 * <p>Mutability is required because some tools (MCP) register dynamically once a server connects.
 * Per turn, the agent runner snapshots the registry into the API's {@code tools[]} payload.
 *
 * <p>Thread safety: registration happens during single-threaded session setup; concurrent reads
 * from background-executor tasks are safe because the underlying {@link LinkedHashMap} is treated
 * as read-only outside the setup phase. (If we ever support hot-reload from a background thread,
 * promote to {@link java.util.concurrent.ConcurrentHashMap}.)
 */
public final class ToolRegistry {

    private final Map<String, Tool> tools = new LinkedHashMap<>();

    public ToolRegistry register(Tool t) {
        tools.put(t.name(), t);
        return this;
    }

    public ToolRegistry registerAll(Collection<Tool> ts) {
        for (Tool t : ts) tools.put(t.name(), t);
        return this;
    }

    public void unregister(String name) { tools.remove(name); }

    public Optional<Tool> get(String name) { return Optional.ofNullable(tools.get(name)); }

    public List<Tool> all() { return new ArrayList<>(tools.values()); }

    public int size() { return tools.size(); }
}
