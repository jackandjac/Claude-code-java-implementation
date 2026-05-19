package com.anthropic.claudecode.tools.lsp;

import java.util.List;

/**
 * Configuration for a language server.
 *
 * <p>{@link #fileExtensions} lists the lower-case file extensions (without the dot) this
 * server handles. {@link com.anthropic.claudecode.tools.lsp.LspManager} routes requests
 * to the first server whose extensions contain the target file's extension.
 */
public record LspServerConfig(
        String name,
        String command,
        List<String> args,
        List<String> fileExtensions
) {
    public LspServerConfig {
        args = args == null ? List.of() : List.copyOf(args);
        fileExtensions = fileExtensions == null ? List.of() : fileExtensions.stream()
                .map(String::toLowerCase)
                .map(s -> s.startsWith(".") ? s.substring(1) : s)
                .toList();
    }
}
