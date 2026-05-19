package com.anthropic.claudecode.tools.worktree;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Manages {@code git worktree} entries created during a session. Each entry tracks the worktree's
 * path and the branch it was created on. On {@link #exitAll()}, any remaining worktrees are
 * removed best-effort.
 *
 * <p>This class shells out to the {@code git} binary; it does not depend on JGit. The session's
 * cwd is used as the repository root.
 */
public final class WorktreeManager {

    public record Entry(String id, Path path, String branch) {}

    private final Map<String, Entry> entries = new LinkedHashMap<>();

    public synchronized Entry create(Path repoRoot, String branch) throws IOException, InterruptedException {
        String id = "wt-" + UUID.randomUUID().toString().substring(0, 8);
        Path target = Files.createTempDirectory("claude-worktree-");
        // `git worktree add -b <branch> <path>` creates a new branch off HEAD.
        // If branch already exists, drop the -b flag.
        int existsRc = runGit(repoRoot, "show-ref", "--verify", "--quiet", "refs/heads/" + branch);
        int rc;
        if (existsRc == 0) {
            rc = runGit(repoRoot, "worktree", "add", target.toString(), branch);
        } else {
            rc = runGit(repoRoot, "worktree", "add", "-b", branch, target.toString());
        }
        if (rc != 0) {
            try { Files.deleteIfExists(target); } catch (IOException ignored) {}
            throw new IOException("git worktree add failed (rc=" + rc + ")");
        }
        Entry e = new Entry(id, target, branch);
        entries.put(id, e);
        return e;
    }

    public synchronized Entry get(String id) { return entries.get(id); }

    public synchronized boolean remove(String id, Path repoRoot) throws IOException, InterruptedException {
        Entry e = entries.remove(id);
        if (e == null) return false;
        int rc = runGit(repoRoot, "worktree", "remove", "--force", e.path().toString());
        return rc == 0;
    }

    public synchronized Map<String, Entry> snapshot() {
        return new LinkedHashMap<>(entries);
    }

    public synchronized void exitAll(Path repoRoot) {
        for (String id : new java.util.ArrayList<>(entries.keySet())) {
            try { remove(id, repoRoot); } catch (Exception ignored) {}
        }
    }

    private static int runGit(Path cwd, String... args) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder();
        java.util.List<String> cmd = new java.util.ArrayList<>();
        cmd.add("git");
        java.util.Collections.addAll(cmd, args);
        pb.command(cmd);
        pb.directory(cwd.toFile());
        pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        pb.redirectError(ProcessBuilder.Redirect.DISCARD);
        Process p = pb.start();
        if (!p.waitFor(30, TimeUnit.SECONDS)) {
            p.destroyForcibly();
            throw new IOException("git command timed out");
        }
        return p.exitValue();
    }
}
