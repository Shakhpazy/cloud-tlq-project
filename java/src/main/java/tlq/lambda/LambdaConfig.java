package tlq.lambda;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

public record LambdaConfig(
        String implementation,
        Path sqlDirectory
) {
    public static LambdaConfig fromEnvironment(
            String stage,
            Map<String, String> environment,
            String packageRoot
    ) throws LambdaException {

        String implementation = environment.get("TLQ_IMPLEMENTATION");

        if (!"java".equals(implementation)) {
            throw new LambdaException(
                    "INVALID_CONFIG",
                    "TLQ_IMPLEMENTATION must be set to java."
            );
        }

        if (!stage.equals("load") && !stage.equals("query")) {
            return new LambdaConfig(implementation, null);
        }

        String sqlDirectoryValue = environment.get("TLQ_SQL_DIR");

        if (sqlDirectoryValue == null || sqlDirectoryValue.isEmpty()) {
            throw new LambdaException(
                    "INVALID_CONFIG",
                    "TLQ_SQL_DIR must be set for the " + stage + " handler."
            );
        }

        Path root = Path.of(packageRoot).toAbsolutePath().normalize();
        Path sqlDirectory = root.resolve(sqlDirectoryValue).normalize();

        if (!Files.isDirectory(sqlDirectory)
                || !Files.isRegularFile(sqlDirectory.resolve("schema.sql"))
                || !Files.isRegularFile(sqlDirectory.resolve("insert-sale.sql"))) {
            throw new LambdaException(
                    "INVALID_CONFIG",
                    "TLQ_SQL_DIR must contain schema.sql and insert-sale.sql."
            );
        }

        if (stage.equals("query")) {
            Path queriesDirectory = sqlDirectory.resolve("queries");

            if (!Files.isDirectory(queriesDirectory)) {
                throw new LambdaException(
                        "INVALID_CONFIG",
                        "TLQ_SQL_DIR must contain a queries directory."
                );
            }
        }

        return new LambdaConfig(implementation, sqlDirectory);
    }
}
