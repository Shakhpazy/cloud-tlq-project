package tlq.lambda;

import tlq.load.LoadEngine;
import tlq.load.LoadResult;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;

public class LoadLambdaHandler extends LambdaHandlerSupport {

    public LoadLambdaHandler() {
        super("load");
    }

    LoadLambdaHandler(ObjectStorage storage) {
        super("load", storage);
    }

    @Override
    protected Map<String, Object> process(
            LambdaRequest request,
            LambdaConfig config,
            Path workDirectory
    ) throws LambdaException, IOException {

        Path inputPath = workDirectory.resolve("cleaned.csv");
        Path databasePath = workDirectory.resolve("sales.sqlite");

        download(request, inputPath);

        LoadResult result;

        try (BufferedReader reader = Files.newBufferedReader(
                inputPath, StandardCharsets.UTF_8)) {

            result = new LoadEngine().load(
                    reader,
                    databasePath,
                    config.sqlDirectory()
            );

        } catch (LoadEngine.LoadException | SQLException exception) {
            throw new LambdaException(
                    "INPUT_DATA_ERROR",
                    exception.getMessage()
            );
        } catch (IOException exception) {
            throw new LambdaException(
                    "INPUT_DATA_ERROR",
                    "The cleaned CSV could not be read or processed."
            );
        }

        upload(
                request,
                "sales.sqlite",
                databasePath,
                "application/octet-stream"
        );

        Map<String, Object> counts = new LinkedHashMap<>();
        counts.put("loaded_rows", result.loadedRows());

        return LambdaResponses.success(
                request,
                config.implementation(),
                "sales.sqlite",
                counts,
                null
        );
    }
}
