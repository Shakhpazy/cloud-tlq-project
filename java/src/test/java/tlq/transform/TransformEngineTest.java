package tlq.transform;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.junit.jupiter.api.Test;

import java.io.Reader;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TransformEngineTest {

    private static final Path FIXTURES =
            Path.of("../tests/fixtures");

    @Test
    void transformsSharedFixtureToExpectedResults() throws Exception {
        TransformEngine engine = new TransformEngine();

        TransformResult result;

        try (Reader reader = Files.newBufferedReader(
                FIXTURES.resolve("sales-input.csv"))) {
            result = engine.transform(reader);
        }

        assertEquals(14, result.inputRows());
        assertEquals(4, result.cleanedRowsCount());
        assertEquals(1, result.duplicateRows());
        assertEquals(9, result.rejectedRows());

        List<List<String>> expectedRows = readCsv(
                FIXTURES.resolve("sales-cleaned.expected.csv")
        );

        // The expected file includes its header; the engine returns data rows.
        assertEquals(expectedRows.subList(1, expectedRows.size()),
                result.cleanedRows());

        List<String> expectedDiagnostics = List.of(
                "2:DUPLICATE_RECORD",
                "5:MISSING_REQUIRED",
                "6:INVALID_DATE",
                "7:INVALID_NUMBER",
                "8:INVALID_NUMBER",
                "9:SHIP_BEFORE_ORDER",
                "10:CONFLICTING_ORDER_ID",
                "11:CONFLICTING_ORDER_ID",
                "12:INVALID_NUMBER",
                "13:MISSING_REQUIRED"
        );

        List<String> actualDiagnostics = result.diagnostics().stream()
                .map(d -> d.dataRow() + ":" + d.reason())
                .toList();

        assertEquals(expectedDiagnostics, actualDiagnostics);
    }

    @Test
    void acceptsOptionalUtf8Bom() throws Exception {
        String csv = Files.readString(FIXTURES.resolve("sales-input.csv"));

        TransformResult result = new TransformEngine().transform(
                new java.io.StringReader("\uFEFF" + csv)
        );

        assertEquals(14, result.inputRows());
        assertEquals(4, result.cleanedRowsCount());
        assertEquals(1, result.duplicateRows());
        assertEquals(9, result.rejectedRows());
    }
    @Test
    void exposesExpectedOutputHeader() {
        assertEquals(15, TransformEngine.outputHeader().size());
        assertEquals("Shipping Days",
                TransformEngine.outputHeader().get(14));
    }

    private List<List<String>> readCsv(Path path) throws Exception {

        try (Reader reader = Files.newBufferedReader(path);
             CSVParser parser = CSVParser.parse(
                     reader,
                     CSVFormat.DEFAULT.builder()
                             .setIgnoreEmptyLines(true)
                             .get())) {

            List<List<String>> rows = new ArrayList<>();

            for (CSVRecord record : parser) {
                List<String> row = new ArrayList<>();
                record.forEach(row::add);
                rows.add(row);
            }

            return rows;
        }
    }
}
