package tlq.lambda;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class LambdaBaselineTest {

    private static final String BUCKET = "project-bucket";
    private static final String RUN_ID = "baseline-100";
    private static final String PREFIX = "runs/baseline-100/java/";

    private static final Map<String, String> ENVIRONMENT = Map.of(
            "TLQ_IMPLEMENTATION", "java",
            "TLQ_SQL_DIR", "../sql"
    );

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void processesOriginal100RowDatasetThroughAllStages() throws Exception {

        Path dataset = Path.of("../data/100 Sales Records.csv")
                .toAbsolutePath()
                .normalize();

        assertTrue(Files.isRegularFile(dataset), "Original dataset must exist.");

        FakeObjectStorage storage = new FakeObjectStorage();

        // Transform
        storage.addInput(BUCKET, "inputs/100-sales.csv", dataset);

        Map<String, Object> transformResponse =
                new TransformLambdaHandler(storage).handle(
                        event("transform", "inputs/100-sales.csv"),
                        ENVIRONMENT,
                        System.getProperty("user.dir")
                );

        assertSuccess(transformResponse, "transform");
        assertEquals(
                Map.of(
                        "input_rows", 100,
                        "cleaned_rows", 100,
                        "duplicate_rows", 0,
                        "rejected_rows", 0
                ),
                transformResponse.get("counts")
        );

        FakeObjectStorage.UploadedObject cleaned =
                storage.getUploaded(BUCKET, PREFIX + "cleaned.csv");

        assertNotNull(cleaned);
        assertEquals("text/csv", cleaned.contentType());

        // Load
        Path cleanedPath = Files.createTempFile("tlq-baseline-cleaned-", ".csv");
        Files.write(cleanedPath, cleaned.content());

        storage.addInput(BUCKET, PREFIX + "cleaned.csv", cleanedPath);

        Map<String, Object> loadResponse =
                new LoadLambdaHandler(storage).handle(
                        event("load", PREFIX + "cleaned.csv"),
                        ENVIRONMENT,
                        System.getProperty("user.dir")
                );

        assertSuccess(loadResponse, "load");
        assertEquals(
                Map.of("loaded_rows", 100),
                loadResponse.get("counts")
        );

        FakeObjectStorage.UploadedObject database =
                storage.getUploaded(BUCKET, PREFIX + "sales.sqlite");

        assertNotNull(database);
        assertEquals("application/octet-stream", database.contentType());

        // Query
        Path databasePath = Files.createTempFile("tlq-baseline-db-", ".sqlite");
        Files.write(databasePath, database.content());

        storage.addInput(BUCKET, PREFIX + "sales.sqlite", databasePath);

        Map<String, Object> queryResponse =
                new QueryLambdaHandler(storage).handle(
                        event("query", PREFIX + "sales.sqlite"),
                        ENVIRONMENT,
                        System.getProperty("user.dir")
                );

        assertSuccess(queryResponse, "query");
        assertEquals(
                Map.of("queries_executed", 5),
                queryResponse.get("counts")
        );

        FakeObjectStorage.UploadedObject queryOutput =
                storage.getUploaded(BUCKET, PREFIX + "query-results.json");

        assertNotNull(queryOutput);
        assertEquals("application/json", queryOutput.contentType());

        JsonNode results = mapper.readTree(queryOutput.content());

        assertEquals(5, results.size());
        assertEquals(
                Set.of(
                        "monthly-revenue",
                        "revenue-profit-by-region",
                        "sales-by-country",
                        "sales-by-item-type",
                        "units-by-sales-channel"
                ),
                mapper.convertValue(results.fieldNames(), Set.class)
        );

        results.fields().forEachRemaining(entry ->
                assertTrue(entry.getValue().isArray())
        );

        Files.deleteIfExists(cleanedPath);
        Files.deleteIfExists(databasePath);
    }

    private Map<String, Object> event(String stage, String inputKey) {
        return Map.of(
                "contract_version", 1,
                "run_id", RUN_ID,
                "stage", stage,
                "input", Map.of(
                        "bucket", BUCKET,
                        "key", inputKey
                ),
                "output", Map.of(
                        "bucket", BUCKET,
                        "prefix", PREFIX
                )
        );
    }

    private void assertSuccess(
            Map<String, Object> response,
            String expectedStage
    ) {
        assertEquals(1, response.get("contract_version"));
        assertEquals(RUN_ID, response.get("run_id"));
        assertEquals("java", response.get("implementation"));
        assertEquals(expectedStage, response.get("stage"));
        assertEquals("ok", response.get("status"));
        assertTrue(response.containsKey("output"));
        assertTrue(response.containsKey("counts"));
        assertFalse(response.containsKey("error"));
    }
}
