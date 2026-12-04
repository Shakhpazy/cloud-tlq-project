package tlq.query;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tlq.load.LoadEngine;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class QueryArtifactWriterTest {

    private static final Path FIXTURES = Path.of("../tests/fixtures");
    private static final Path SQL_DIRECTORY = Path.of("../sql");
    private static final Path QUERY_DIRECTORY =
            Path.of("../sql/queries");

    @TempDir
    Path tempDirectory;

    @Test
    void writesQueryResultsMatchingSharedFixture() throws Exception {
        Path database = tempDirectory.resolve("sales.sqlite");

        LoadEngine loadEngine = new LoadEngine();

        try (var reader = Files.newBufferedReader(
                FIXTURES.resolve("sales-cleaned.expected.csv"))) {
            loadEngine.load(reader, database, SQL_DIRECTORY);
        }

        QueryEngine queryEngine = new QueryEngine();
        QueryResult result = queryEngine.execute(database, QUERY_DIRECTORY);

        Path output = tempDirectory.resolve("output/query-results.json");

        new QueryArtifactWriter().write(result, output);

        assertTrue(Files.exists(output));

        ObjectMapper mapper = new ObjectMapper();

        JsonNode expected = mapper.readTree(
                FIXTURES.resolve("sales-queries.expected.json").toFile()
        );

        JsonNode actual = mapper.readTree(output.toFile());

        assertEquals(expected, actual);
    }
}
