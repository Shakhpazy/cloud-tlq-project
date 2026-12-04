package tlq.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public abstract class LambdaHandlerSupport
        implements RequestHandler<Map<String, Object>, Map<String, Object>> {

    private static final Pattern RUN_ID_PATTERN =
            Pattern.compile("[A-Za-z0-9][A-Za-z0-9_-]{0,63}");

    private final String stage;
    private final ObjectStorage storage;

    protected LambdaHandlerSupport(String stage) {
        this(stage, new S3ObjectStorage());
    }

    protected LambdaHandlerSupport(String stage, ObjectStorage storage) {
        this.stage = stage;
        this.storage = storage;
    }

    @Override
    public final Map<String, Object> handleRequest(
            Map<String, Object> event,
            Context context
    ) {
        return handle(event);
    }

    public final Map<String, Object> handle(Map<String, Object> event) {
        Map<String, String> environment = System.getenv();

        String packageRoot = environment.get("LAMBDA_TASK_ROOT");

        if (packageRoot == null || packageRoot.isEmpty()) {
            packageRoot = System.getProperty("user.dir");
        }

        return handle(event, environment, packageRoot);
    }

    public final Map<String, Object> handle(
            Map<String, Object> event,
            Map<String, String> environment,
            String packageRoot
    ) {
        String runId = validRunId(event);
        String implementation = null;
        Path workDirectory = null;

        try {
            LambdaConfig config = LambdaConfig.fromEnvironment(
                    stage,
                    environment,
                    packageRoot
            );

            implementation = config.implementation();

            LambdaRequest request = LambdaRequest.parse(event, stage);
            runId = request.runId();

            workDirectory = Files.createTempDirectory("tlq-" + stage + "-");

            return process(request, config, workDirectory);

        } catch (LambdaException exception) {
            return LambdaResponses.error(
                    runId,
                    exception.code().equals("INVALID_CONFIG")
                            ? null : implementation,
                    stage,
                    exception.code(),
                    exception.getMessage()
            );

        } catch (IOException exception) {
            return LambdaResponses.error(
                    runId,
                    implementation,
                    stage,
                    "INTERNAL_ERROR",
                    "The handler could not prepare or clean up its working files."
            );

        } catch (RuntimeException exception) {
            return LambdaResponses.error(
                    runId,
                    implementation,
                    stage,
                    "INTERNAL_ERROR",
                    "An unexpected internal error occurred."
            );

        } finally {
            deleteWorkDirectory(workDirectory);
        }
    }

    protected abstract Map<String, Object> process(
            LambdaRequest request,
            LambdaConfig config,
            Path workDirectory
    ) throws LambdaException, IOException;

    protected Path download(
            LambdaRequest request,
            Path destination
    ) throws LambdaException {

        try {
            storage.download(
                    request.input().bucket(),
                    request.input().key(),
                    destination
            );
            return destination;
        } catch (RuntimeException exception) {
            throw new LambdaException(
                    "STORAGE_ERROR",
                    "Could not download the input object from S3."
            );
        }
    }

    protected void upload(
            LambdaRequest request,
            String filename,
            Path source,
            String contentType
    ) throws LambdaException {

        try {
            storage.upload(
                    request.output().bucket(),
                    request.output().key(filename),
                    source,
                    contentType
            );
        } catch (RuntimeException exception) {
            throw new LambdaException(
                    "STORAGE_ERROR",
                    "Could not upload an output artifact to S3."
            );
        }
    }

    private String validRunId(Map<String, Object> event) {
        if (event == null) {
            return null;
        }

        Object value = event.get("run_id");

        if (value instanceof String runId
                && RUN_ID_PATTERN.matcher(runId).matches()) {
            return runId;
        }

        return null;
    }

    private void deleteWorkDirectory(Path directory) {
        if (directory == null || !Files.exists(directory)) {
            return;
        }

        try (Stream<Path> paths = Files.walk(directory)) {
            paths.sorted((first, second) ->
                            second.getNameCount() - first.getNameCount())
                    .forEach(path -> {
                        try {
                            Files.deleteIfExists(path);
                        } catch (IOException ignored) {
                            // Best-effort cleanup of invocation-specific files.
                        }
                    });
        } catch (IOException ignored) {
            // Best-effort cleanup.
        }
    }
}
