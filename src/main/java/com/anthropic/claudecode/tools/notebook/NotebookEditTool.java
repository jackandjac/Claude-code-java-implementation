package com.anthropic.claudecode.tools.notebook;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.tools.ToolContext;
import com.anthropic.claudecode.tools.ToolKind;
import com.anthropic.claudecode.tools.ToolResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Edits cells in a Jupyter {@code .ipynb} notebook.
 *
 * <p>Supports three edit modes:
 * <ul>
 *   <li>{@code replace} (default): replaces the source of an existing cell. Outputs are cleared
 *       when the target is a code cell.</li>
 *   <li>{@code insert}: inserts a new cell after the cell identified by {@code cell_id}, or at
 *       the start when {@code cell_id} is absent.</li>
 *   <li>{@code delete}: removes the cell identified by {@code cell_id}.</li>
 * </ul>
 *
 * <p>Cells are located by exact id match first, then by the literal string {@code "cell-N"}
 * (zero-based index fallback).
 */
public final class NotebookEditTool implements Tool {

    @Override public String name() { return "NotebookEdit"; }
    @Override public ToolKind kind() { return ToolKind.MUTATING; }

    @Override
    public String description() {
        return """
               Edit a Jupyter notebook (.ipynb) cell.

               Required: notebook_path (absolute), new_source (or empty for delete).
               edit_mode: replace (default) | insert | delete.
               cell_type: code | markdown (required when edit_mode=insert).
               cell_id: cell id or "cell-N" index. Required unless inserting at start.

               Outputs are cleared for code cells on replace.
               """;
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "notebook_path", Map.of("type", "string"),
                        "cell_id", Map.of("type", "string"),
                        "new_source", Map.of("type", "string"),
                        "cell_type", Map.of("type", "string", "enum", List.of("code", "markdown")),
                        "edit_mode", Map.of("type", "string", "enum", List.of("replace", "insert", "delete"))
                ),
                "required", List.of("notebook_path", "new_source")
        );
    }

    @Override
    public ToolResult execute(JsonNode input, ToolContext ctx) {
        String pathStr = input.path("notebook_path").asText("");
        if (pathStr.isBlank()) return ToolResult.error("notebook_path is required");
        Path path = Path.of(pathStr);
        if (!path.isAbsolute()) return ToolResult.error("notebook_path must be absolute: " + pathStr);
        if (!Files.isRegularFile(path)) return ToolResult.error("Notebook not found: " + pathStr);

        String mode = input.path("edit_mode").asText("replace");
        String cellId = input.path("cell_id").asText("");
        String newSource = input.path("new_source").asText("");
        String cellType = input.path("cell_type").asText("");

        ObjectMapper json = ctx.svc != null && ctx.svc.json != null ? ctx.svc.json : new ObjectMapper();

        try {
            ObjectNode nb = (ObjectNode) json.readTree(Files.readString(path));
            ArrayNode cells = (ArrayNode) nb.path("cells");
            if (cells == null || cells.isMissingNode()) {
                return ToolResult.error("Notebook has no 'cells' array");
            }

            return switch (mode) {
                case "insert" -> insert(nb, cells, cellId, newSource, cellType, path, json);
                case "delete" -> delete(nb, cells, cellId, path, json);
                case "replace" -> replace(nb, cells, cellId, newSource, path, json);
                default -> ToolResult.error("Unknown edit_mode: " + mode);
            };
        } catch (IOException e) {
            return ToolResult.error("Failed to read/write notebook: " + e.getMessage());
        }
    }

    private ToolResult replace(ObjectNode nb, ArrayNode cells, String cellId,
                                String newSource, Path path, ObjectMapper json) throws IOException {
        int idx = findCell(cells, cellId);
        if (idx < 0) return ToolResult.error("Cell not found: " + cellId);
        ObjectNode cell = (ObjectNode) cells.get(idx);
        cell.put("source", newSource);
        if ("code".equals(cell.path("cell_type").asText())) {
            cell.set("outputs", json.createArrayNode());
            cell.putNull("execution_count");
        }
        Files.writeString(path, json.writerWithDefaultPrettyPrinter().writeValueAsString(nb));
        return ToolResult.ok("Replaced cell " + cellAsId(cell, idx) + " in " + path);
    }

    private ToolResult insert(ObjectNode nb, ArrayNode cells, String cellId,
                               String newSource, String cellType, Path path, ObjectMapper json) throws IOException {
        if (cellType.isEmpty()) return ToolResult.error("cell_type is required for insert");
        if (!cellType.equals("code") && !cellType.equals("markdown")) {
            return ToolResult.error("cell_type must be 'code' or 'markdown'");
        }
        int afterIdx = cellId.isEmpty() ? -1 : findCell(cells, cellId);
        if (!cellId.isEmpty() && afterIdx < 0) return ToolResult.error("Cell not found: " + cellId);

        ObjectNode newCell = json.createObjectNode();
        newCell.put("id", UUID.randomUUID().toString().substring(0, 8));
        newCell.put("cell_type", cellType);
        newCell.put("source", newSource);
        newCell.set("metadata", json.createObjectNode());
        if (cellType.equals("code")) {
            newCell.set("outputs", json.createArrayNode());
            newCell.putNull("execution_count");
        }
        cells.insert(afterIdx + 1, newCell);
        Files.writeString(path, json.writerWithDefaultPrettyPrinter().writeValueAsString(nb));
        return ToolResult.ok("Inserted " + cellType + " cell at index " + (afterIdx + 1) + " in " + path);
    }

    private ToolResult delete(ObjectNode nb, ArrayNode cells, String cellId,
                               Path path, ObjectMapper json) throws IOException {
        if (cellId.isEmpty()) return ToolResult.error("cell_id is required for delete");
        int idx = findCell(cells, cellId);
        if (idx < 0) return ToolResult.error("Cell not found: " + cellId);
        cells.remove(idx);
        Files.writeString(path, json.writerWithDefaultPrettyPrinter().writeValueAsString(nb));
        return ToolResult.ok("Deleted cell " + cellId + " from " + path);
    }

    /** Resolves a cell id: exact id match first, then "cell-N" index fallback. Returns -1 if not found. */
    static int findCell(ArrayNode cells, String cellId) {
        if (cellId == null || cellId.isEmpty()) return -1;
        for (int i = 0; i < cells.size(); i++) {
            if (cellId.equals(cells.get(i).path("id").asText(null))) return i;
        }
        if (cellId.startsWith("cell-")) {
            try {
                int n = Integer.parseInt(cellId.substring(5));
                if (n >= 0 && n < cells.size()) return n;
            } catch (NumberFormatException ignore) { /* not a numeric fallback */ }
        }
        return -1;
    }

    private static String cellAsId(ObjectNode cell, int idx) {
        String id = cell.path("id").asText(null);
        return id != null ? id : ("cell-" + idx);
    }
}
