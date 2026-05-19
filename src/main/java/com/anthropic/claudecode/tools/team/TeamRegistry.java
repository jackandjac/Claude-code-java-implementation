package com.anthropic.claudecode.tools.team;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** In-memory registry of teams (subagent templates). */
public final class TeamRegistry {

    private final Map<String, Team> teams = new LinkedHashMap<>();

    public synchronized void put(Team t) { teams.put(t.name(), t); }
    public synchronized boolean remove(String name) { return teams.remove(name) != null; }
    public synchronized Optional<Team> get(String name) { return Optional.ofNullable(teams.get(name)); }
    public synchronized Collection<Team> all() { return new LinkedHashMap<>(teams).values(); }
}
