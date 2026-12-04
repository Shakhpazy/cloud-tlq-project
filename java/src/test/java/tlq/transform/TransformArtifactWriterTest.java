package tlq.transform;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class TransformArtifactWriterTest {

    private static final Path FIXTURES =
            Path.of("../tests/fixtures");

    @TempDir
    Path tempDirectory;

    @Test
    void writesCleanedCsvAndDiagnosticsMatchingFixtures() throws Exception {
        TransformEngine engine = new TransformEngine();
        TransformResult result;

        try (Reader reader = Files.newBufferedReader(
                FIXTURES.resolve("sales-input.csv"))) {
            result = engine.transform(reader);
        }

        Path cleanedOutput = tempDirectory.resolve("cleaned.csv");
        Path diagnosticsOutput =
                tempDirectory.resolve("diagnostics.json");

        new TransformArtifactWriter().write(
                result, cleanedOutput, diagnosticsOutput
        );

        // Compare the complete CSV output, including line endings.
        assertEquals(
                Files.readString(
                        FIXTURES.resolve("sales-cleaned.expected.csv")),
                Files.readString(cleanedOutput)
        );

        // Compare JSON structures rather than whitespace formatting.
        ObjectMapper mapper = new ObjectMapper();

        JsonNode expected = mapper.readTree(
                FIXTURES.resolve("sales-diagnostics.expected.json").toFile()
        );

        JsonNode actual = mapper.readTree(diagnosticsOutput.toFile());

        assertEquals(expected, actual);
    }
}
