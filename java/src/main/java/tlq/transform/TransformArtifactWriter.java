package tlq.transform;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.apache.commons.csv.QuoteMode;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class TransformArtifactWriter {

    private final ObjectMapper objectMapper = new ObjectMapper();

    public void write(
            TransformResult result,
            Path cleanedCsvPath,
            Path diagnosticsJsonPath
    ) throws IOException {

        writeCleanedCsv(result, cleanedCsvPath);
        writeDiagnostics(result, diagnosticsJsonPath);
    }

    private void writeCleanedCsv(
            TransformResult result,
            Path path
    ) throws IOException {

        createParentDirectory(path);

        CSVFormat format = CSVFormat.DEFAULT.builder()
                .setRecordSeparator("\n")
                .setQuoteMode(QuoteMode.MINIMAL)
                .get();

        try (BufferedWriter writer = Files.newBufferedWriter(
                path, StandardCharsets.UTF_8);
             CSVPrinter printer = new CSVPrinter(writer, format)) {

            printer.printRecord(TransformEngine.outputHeader());

            for (List<String> row : result.cleanedRows()) {
                printer.printRecord(row);
            }
        }
    }

    private void writeDiagnostics(
            TransformResult result,
            Path path
    ) throws IOException {

        createParentDirectory(path);

        Map<String, Object> json = new LinkedHashMap<>();
        json.put("input_rows", result.inputRows());
        json.put("cleaned_rows", result.cleanedRowsCount());
        json.put("duplicate_rows", result.duplicateRows());
        json.put("rejected_rows", result.rejectedRows());

        List<Map<String, Object>> diagnostics = new ArrayList<>();

        for (TransformResult.Diagnostic diagnostic : result.diagnostics()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("data_row", diagnostic.dataRow());
            item.put("reason", diagnostic.reason());
            diagnostics.add(item);
        }

        json.put("diagnostics", diagnostics);

        String contents = objectMapper.writerWithDefaultPrettyPrinter()
                .writeValueAsString(json);

        Files.writeString(
                path,
                contents + "\n",
                StandardCharsets.UTF_8
        );
    }

    private void createParentDirectory(Path path) throws IOException {
        Path parent = path.toAbsolutePath().getParent();

        if (parent != null) {
            Files.createDirectories(parent);
        }
    }
}
