package tlq.lambda;

import tlq.transform.TransformArtifactWriter;
import tlq.transform.TransformEngine;
import tlq.transform.TransformResult;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

public class TransformLambdaHandler extends LambdaHandlerSupport {

    public TransformLambdaHandler() {
        super("transform");
    }

    TransformLambdaHandler(ObjectStorage storage) {
        super("transform", storage);
    }

    @Override
    protected Map<String, Object> process(
            LambdaRequest request,
            LambdaConfig config,
            Path workDirectory
    ) throws LambdaException, IOException {

        Path inputPath = workDirectory.resolve("input.csv");
        Path cleanedPath = workDirectory.resolve("cleaned.csv");
        Path diagnosticsPath = workDirectory.resolve("diagnostics.json");

        download(request, inputPath);

        TransformResult result;

        try (BufferedReader reader = Files.newBufferedReader(
                inputPath, StandardCharsets.UTF_8)) {

            result = new TransformEngine().transform(reader);

        } catch (TransformEngine.InputFormatException exception) {
            throw new LambdaException(
                    "INPUT_FORMAT_ERROR",
                    exception.getMessage()
            );
        } catch (IOException exception) {
            throw new LambdaException(
                    "INPUT_FORMAT_ERROR",
                    "The input CSV could not be parsed."
            );
        }

        new TransformArtifactWriter().write(
                result,
                cleanedPath,
                diagnosticsPath
        );

        upload(
                request,
                "cleaned.csv",
                cleanedPath,
                "text/csv"
        );

        upload(
                request,
                "diagnostics.json",
                diagnosticsPath,
                "application/json"
        );

        Map<String, Object> counts = new LinkedHashMap<>();
        counts.put("input_rows", result.inputRows());
        counts.put("cleaned_rows", result.cleanedRowsCount());
        counts.put("duplicate_rows", result.duplicateRows());
        counts.put("rejected_rows", result.rejectedRows());

        return LambdaResponses.success(
                request,
                config.implementation(),
                "cleaned.csv",
                counts,
                "diagnostics.json"
        );
    }
}
