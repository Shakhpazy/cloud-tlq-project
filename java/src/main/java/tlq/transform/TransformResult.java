package tlq.transform;

import java.util.List;

public record TransformResult(
        List<List<String>> cleanedRows,
        List<Diagnostic> diagnostics,
        int inputRows,
        int duplicateRows,
        int rejectedRows
) {
    public int cleanedRowsCount() {
        return cleanedRows.size();
    }

    public record Diagnostic(int dataRow, String reason) {}
}