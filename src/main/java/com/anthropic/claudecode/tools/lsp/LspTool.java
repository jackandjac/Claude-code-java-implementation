package com.anthropic.claudecode.tools.lsp;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolKind;
import com.anthropic.claudecode.tools.ToolResult;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Single tool that exposes three LSP operations to the model:
 * {@code hover}, {@code goToDefinition}, {@code diagnostics}.
 *
 * <p>Input always includes a {@code file} (absolute path) and an {@code operation}.
 * Hover and goToDefinition additionally require {@code line} and {@code character}
 * (zero-based, matching the LSP wire format).
 */
public final class LspTool implements Tool {

    @Override public String name() { return "LSP"; }
    @Override public ToolKind kind() { return ToolKind.READ_ONLY; }

    @Override
    public String description() {
        return """
               Query a language server for hover info, definition location, or diagnostics.

               operation: "hover" | "goToDefinition" | "diagnostics"
               file: absolute path
               line, character: zero-based, required for hover/goToDefinition

               Configure servers in ~/.claude-code-java/lsp.json or .lsp.json.
               """;
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "operation", Map.of("type", "string",
                                "enum", List.of("hover", "goToDefinition", "diagnostics")),
                        "file", Map.of("type", "string"),
                        "line", Map.of("type", "integer"),
                        "character", Map.of("type", "integer")
                ),
                "required", List.of("operation", "file")
        );
    }

    @Override
    public ToolResult execute(JsonNode input, ToolContext ctx) {
        LspManager mgr = ctx.svc == null ? null : ctx.svc.lspManager();
        if (mgr == null) return ToolResult.error("LspManager not configured");

        String op = input.path("operation").asText("");
        String fileStr = input.path("file").asText("");
        if (op.isBlank() || fileStr.isBlank()) return ToolResult.error("operation and file are required");

        Path file = Path.of(fileStr);
        if (!file.isAbsolute()) return ToolResult.error("file must be absolute: " + fileStr);
        if (!Files.isRegularFile(file)) return ToolResult.error("file not found: " + fileStr);

        LspClient client = mgr.clientFor(file);
        if (client == null) {
            return ToolResult.error("No LSP server configured for " + file.getFileName()
                    + ". Active servers: " + mgr.activeServers() + ". Failures: " + mgr.failures());
        }

        try {
            return switch (op) {
                case "hover" -> renderHover(client.hover(file, intArg(input, "line"), intArg(input, "character")));
                case "goToDefinition" -> renderDefinition(client.definition(file, intArg(input, "line"), intArg(input, "character")));
                case "diagnostics" -> renderDiagnostics(client.diagnostics(file));
                default -> ToolResult.error("Unknown operation: " + op);
            };
        } catch (IOException e) {
            return ToolResult.error("LSP error: " + e.getMessage());
        }
    }

    private static int intArg(JsonNode input, String name) {
        JsonNode n = input.path(name);
        return n.isInt() || n.isLong() ? n.asInt() : 0;
    }

    private ToolResult renderHover(JsonNode result) {
        if (result == null || result.isNull() || result.isMissingNode()) {
            return ToolResult.ok("(no hover information)");
        }
        JsonNode contents = result.path("contents");
        if (contents.isTextual()) return ToolResult.ok(contents.asText());
        if (contents.isObject()) {
            String value = contents.path("value").asText("");
            return ToolResult.ok(value.isEmpty() ? contents.toString() : value);
        }
        if (contents.isArray()) {
            StringBuilder sb = new StringBuilder();
            for (JsonNode part : contents) {
                if (!sb.isEmpty()) sb.append("\n\n");
                if (part.isTextual()) sb.append(part.asText());
                else sb.append(part.path("value").asText(part.toString()));
            }
            return ToolResult.ok(sb.toString());
        }
        return ToolResult.ok(result.toString());
    }

    private ToolResult renderDefinition(JsonNode result) {
        if (result == null || result.isNull() || result.isMissingNode()) {
            return ToolResult.ok("(no definition found)");
        }
        StringBuilder sb = new StringBuilder();
        JsonNode arr = result.isArray() ? result : null;
        if (arr == null) arr = result.isObject() ? result : null;
        if (arr == null) return ToolResult.ok(result.toString());

        if (arr.isObject()) {
            appendLocation(sb, arr);
        } else {
            for (JsonNode loc : arr) appendLocation(sb, loc);
        }
        return ToolResult.ok(sb.length() == 0 ? "(no definition found)" : sb.toString());
    }

    private void appendLocation(StringBuilder sb, JsonNode loc) {
        String uri = loc.path("uri").asText(loc.path("targetUri").asText(""));
        JsonNode range = loc.has("range") ? loc.path("range") : loc.path("targetRange");
        int line = range.path("start").path("line").asInt(0);
        int ch = range.path("start").path("character").asInt(0);
        if (!sb.isEmpty()) sb.append('\n');
        sb.append(uri).append(':').append(line + 1).append(':').append(ch + 1);
    }

    private ToolResult renderDiagnostics(JsonNode diags) {
        if (diags == null || !diags.isArray() || diags.size() == 0) {
            return ToolResult.ok("(no diagnostics)");
        }
        StringBuilder sb = new StringBuilder();
        for (JsonNode d : diags) {
            int sev = d.path("severity").asInt(1);
            String sevStr = switch (sev) { case 1 -> "ERROR"; case 2 -> "WARN"; case 3 -> "INFO"; case 4 -> "HINT"; default -> "?"; };
            int line = d.path("range").path("start").path("line").asInt(0) + 1;
            int ch = d.path("range").path("start").path("character").asInt(0) + 1;
            sb.append(sevStr).append(' ').append(line).append(':').append(ch)
              .append(' ').append(d.path("message").asText("")).append('\n');
        }
        return ToolResult.ok(sb.toString());
    }
}
