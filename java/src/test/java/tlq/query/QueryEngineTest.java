package tlq.query;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tlq.load.LoadEngine;
import tlq.transform.TransformEngine;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class QueryEngineTest {

    private static final Path CLEANED_FIXTURE =
            Path.of("../tests/fixtures/sales-cleaned.expected.csv");

    private static final Path EXPECTED_RESULTS =
            Path.of("../tests/fixtures/sales-queries.expected.json");

    private static final Path SQL_DIRECTORY = Path.of("../sql");

    private static final Path QUERY_DIRECTORY =
            Path.of("../sql/queries");

    private static final List<String> EXPECTED_QUERY_NAMES = List.of(
            "monthly-revenue",
            "revenue-profit-by-region",
            "sales-by-country",
            "sales-by-item-type",
            "units-by-sales-channel"
    );

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @TempDir
    Path tempDirectory;

    @Test
    void matchesSharedExpectedQueryResults() throws Exception {
        Path database = tempDirectory.resolve("sales.sqlite");

        LoadEngine loadEngine = new LoadEngine();

        try (var reader = Files.newBufferedReader(CLEANED_FIXTURE)) {
            loadEngine.load(reader, database, SQL_DIRECTORY);
        }

        QueryEngine queryEngine = new QueryEngine();
        QueryResult result = queryEngine.execute(database, QUERY_DIRECTORY);

        assertEquals(5, result.queriesExecuted());
        assertEquals(EXPECTED_QUERY_NAMES,
                List.copyOf(result.results().keySet()));

        JsonNode expected = MAPPER.readTree(EXPECTED_RESULTS.toFile());
        JsonNode actual = MAPPER.readTree(
                MAPPER.writeValueAsBytes(result.results()));

        assertEquals(expected, actual);
    }

    @Test
    void returnsFiveEmptyResultsForEmptyDatabase() throws Exception {
        Path database = tempDirectory.resolve("empty.sqlite");

        String header = String.join(",",
                TransformEngine.outputHeader());

        LoadEngine loadEngine = new LoadEngine();
        loadEngine.load(new java.io.StringReader(header + "\n"),
                database, SQL_DIRECTORY);

        QueryEngine queryEngine = new QueryEngine();
        QueryResult result = queryEngine.execute(database, QUERY_DIRECTORY);

        assertEquals(5, result.queriesExecuted());
        assertEquals(EXPECTED_QUERY_NAMES,
                List.copyOf(result.results().keySet()));

        for (String queryName : EXPECTED_QUERY_NAMES) {
            assertTrue(result.results().containsKey(queryName));
            assertTrue(result.results().get(queryName).isEmpty(),
                    queryName + " should return no rows for an empty database");
        }
    }
}
