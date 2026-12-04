package tlq.lambda;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class LambdaHandlerTest {

    private static final String BUCKET = "project-bucket";
    private static final String RUN_ID = "demo-001";
    private static final String PREFIX = "runs/demo-001/java/";

    private static final Map<String, String> ENVIRONMENT = Map.of(
            "TLQ_IMPLEMENTATION", "java",
            "TLQ_SQL_DIR", "../sql"
    );

    private final ObjectMapper mapper = new ObjectMapper();

    @TempDir
    Path tempDirectory;

    @Test
    void completesTransformLoadAndQueryPipeline() throws Exception {

        Path fixtures = Path.of("../tests/fixtures").toAbsolutePath().normalize();

        Path inputCsv = fixtures.resolve("sales-input.csv");
        Path expectedCleanedCsv = fixtures.resolve("sales-cleaned.expected.csv");
        Path expectedDiagnostics = fixtures.resolve("sales-diagnostics.expected.json");
        Path expectedQueries = fixtures.resolve("sales-queries.expected.json");

        FakeObjectStorage storage = new FakeObjectStorage();

        // Stage 1: Transform
        storage.addInput(BUCKET, "inputs/sales.csv", inputCsv);

        TransformLambdaHandler transformHandler =
                new TransformLambdaHandler(storage);

        Map<String, Object> transformResponse = transformHandler.handle(
                event("transform", "inputs/sales.csv"),
                ENVIRONMENT,
                System.getProperty("user.dir")
        );

        assertSuccess(transformResponse, "transform");
        assertEquals(
                Map.of(
                        "input_rows", 14,
                        "cleaned_rows", 4,
                        "duplicate_rows", 1,
                        "rejected_rows", 9
                ),
                transformResponse.get("counts")
        );

        FakeObjectStorage.UploadedObject cleanedObject =
                storage.getUploaded(BUCKET, PREFIX + "cleaned.csv");

        FakeObjectStorage.UploadedObject diagnosticsObject =
                storage.getUploaded(BUCKET, PREFIX + "diagnostics.json");

        assertNotNull(cleanedObject);
        assertNotNull(diagnosticsObject);

        assertEquals("text/csv", cleanedObject.contentType());
        assertEquals("application/json", diagnosticsObject.contentType());

        assertArrayEquals(
                Files.readAllBytes(expectedCleanedCsv),
                cleanedObject.content()
        );

        assertEquals(
                mapper.readTree(expectedDiagnostics.toFile()),
                mapper.readTree(diagnosticsObject.content())
        );

        // Stage 2: Load
        Path cleanedInput = tempDirectory.resolve("cleaned.csv");
        Files.write(cleanedInput, cleanedObject.content());

        storage.addInput(
                BUCKET,
                PREFIX + "cleaned.csv",
                cleanedInput
        );

        LoadLambdaHandler loadHandler = new LoadLambdaHandler(storage);

        Map<String, Object> loadResponse = loadHandler.handle(
                event("load", PREFIX + "cleaned.csv"),
                ENVIRONMENT,
                System.getProperty("user.dir")
        );

        assertSuccess(loadResponse, "load");
        assertEquals(
                Map.of("loaded_rows", 4),
                loadResponse.get("counts")
        );

        FakeObjectStorage.UploadedObject databaseObject =
                storage.getUploaded(BUCKET, PREFIX + "sales.sqlite");

        assertNotNull(databaseObject);
        assertEquals("application/octet-stream", databaseObject.contentType());
        assertTrue(databaseObject.content().length > 0);

        // Stage 3: Query
        Path databaseInput = tempDirectory.resolve("sales.sqlite");
        Files.write(databaseInput, databaseObject.content());

        storage.addInput(
                BUCKET,
                PREFIX + "sales.sqlite",
                databaseInput
        );

        QueryLambdaHandler queryHandler = new QueryLambdaHandler(storage);

        Map<String, Object> queryResponse = queryHandler.handle(
                event("query", PREFIX + "sales.sqlite"),
                ENVIRONMENT,
                System.getProperty("user.dir")
        );

        assertSuccess(queryResponse, "query");
        assertEquals(
                Map.of("queries_executed", 5),
                queryResponse.get("counts")
        );

        FakeObjectStorage.UploadedObject queryObject =
                storage.getUploaded(BUCKET, PREFIX + "query-results.json");

        assertNotNull(queryObject);
        assertEquals("application/json", queryObject.contentType());

        assertEquals(
                mapper.readTree(expectedQueries.toFile()),
                mapper.readTree(queryObject.content())
        );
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
