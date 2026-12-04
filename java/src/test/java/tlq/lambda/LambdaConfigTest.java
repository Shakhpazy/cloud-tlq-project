package tlq.lambda;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class LambdaConfigTest {

    @TempDir
    Path tempDirectory;

    @Test
    void transformOnlyRequiresImplementation() throws Exception {
        LambdaConfig config = LambdaConfig.fromEnvironment(
                "transform",
                Map.of("TLQ_IMPLEMENTATION", "java"),
                tempDirectory.toString()
        );

        assertEquals("java", config.implementation());
        assertNull(config.sqlDirectory());
    }

    @Test
    void loadRequiresValidSqlDirectory() throws Exception {
        Files.createFile(tempDirectory.resolve("schema.sql"));
        Files.createFile(tempDirectory.resolve("insert-sale.sql"));

        LambdaConfig config = LambdaConfig.fromEnvironment(
                "load",
                Map.of(
                        "TLQ_IMPLEMENTATION", "java",
                        "TLQ_SQL_DIR", "."
                ),
                tempDirectory.toString()
        );

        assertEquals(tempDirectory, config.sqlDirectory());
    }

    @Test
    void queryRequiresQueriesDirectory() throws Exception {
        Files.createFile(tempDirectory.resolve("schema.sql"));
        Files.createFile(tempDirectory.resolve("insert-sale.sql"));
        Files.createDirectory(tempDirectory.resolve("queries"));

        LambdaConfig config = LambdaConfig.fromEnvironment(
                "query",
                Map.of(
                        "TLQ_IMPLEMENTATION", "java",
                        "TLQ_SQL_DIR", "."
                ),
                tempDirectory.toString()
        );

        assertEquals(tempDirectory, config.sqlDirectory());
    }

    @Test
    void missingImplementationIsInvalidConfig() {
        LambdaException exception = assertThrows(
                LambdaException.class,
                () -> LambdaConfig.fromEnvironment(
                        "transform",
                        Map.of(),
                        tempDirectory.toString()
                )
        );

        assertEquals("INVALID_CONFIG", exception.code());
    }

    @Test
    void missingSqlDirectoryIsInvalidConfig() {
        LambdaException exception = assertThrows(
                LambdaException.class,
                () -> LambdaConfig.fromEnvironment(
                        "load",
                        Map.of("TLQ_IMPLEMENTATION", "java"),
                        tempDirectory.toString()
                )
        );

        assertEquals("INVALID_CONFIG", exception.code());
    }
}
