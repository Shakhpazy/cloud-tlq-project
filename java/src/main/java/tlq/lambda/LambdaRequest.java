package tlq.lambda;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

public record LambdaRequest(
        int contractVersion,
        String runId,
        String stage,
        InputLocation input,
        OutputDestination output
) {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final Pattern RUN_ID_PATTERN =
            Pattern.compile("[A-Za-z0-9][A-Za-z0-9_-]{0,63}");

    public static LambdaRequest parse(
            Object event,
            String expectedStage
    ) throws LambdaException {

        if (event == null) {
            throw invalidEvent("Request must be a JSON object.");
        }

        JsonNode root = MAPPER.valueToTree(event);

        if (!root.isObject()) {
            throw invalidEvent("Request must be a JSON object.");
        }

        requireExactFields(
                root,
                Set.of("contract_version", "run_id", "stage", "input", "output"),
                "Request"
        );

        JsonNode version = root.get("contract_version");

        if (version == null || !version.isIntegralNumber()
                || !version.canConvertToInt() || version.intValue() != 1) {
            throw invalidEvent("contract_version must be the integer 1.");
        }

        String runId = requiredString(root, "run_id");

        if (!RUN_ID_PATTERN.matcher(runId).matches()) {
            throw invalidEvent("run_id must contain 1-64 valid ASCII characters "
                    + "and begin with a letter or digit.");
        }

        String stage = requiredString(root, "stage");

        if (!stage.equals(expectedStage)) {
            throw invalidEvent("Request stage must be '" + expectedStage + "'.");
        }

        if (!Set.of("transform", "load", "query").contains(stage)) {
            throw invalidEvent("Unknown request stage.");
        }

        JsonNode inputNode = root.get("input");
        JsonNode outputNode = root.get("output");

        requireExactFields(
                inputNode,
                Set.of("bucket", "key"),
                "input"
        );

        requireExactFields(
                outputNode,
                Set.of("bucket", "prefix"),
                "output"
        );

        String inputBucket = requiredString(inputNode, "bucket");
        String inputKey = requiredString(inputNode, "key");
        String outputBucket = requiredString(outputNode, "bucket");
        String outputPrefix = requiredString(outputNode, "prefix");

        validateBucket(inputBucket, "input.bucket");
        validateBucket(outputBucket, "output.bucket");

        String expectedPrefix = "runs/" + runId + "/java/";

        if (!outputPrefix.equals(expectedPrefix)) {
            throw invalidEvent(
                    "output.prefix must equal '" + expectedPrefix + "'."
            );
        }

        InputLocation input = new InputLocation(inputBucket, inputKey);
        OutputDestination output =
                new OutputDestination(outputBucket, outputPrefix);

        String[] plannedFiles = switch (stage) {
            case "transform" -> new String[]{"cleaned.csv", "diagnostics.json"};
            case "load" -> new String[]{"sales.sqlite"};
            case "query" -> new String[]{"query-results.json"};
            default -> throw invalidEvent("Unknown request stage.");
        };

        for (String filename : plannedFiles) {
            String outputKey = outputPrefix + filename;

            if (inputBucket.equals(outputBucket)
                    && inputKey.equals(outputKey)) {
                throw invalidEvent(
                        "An output artifact cannot overwrite the input object."
                );
            }
        }

        return new LambdaRequest(1, runId, stage, input, output);
    }

    private static String requiredString(JsonNode parent, String field)
            throws LambdaException {

        JsonNode value = parent.get(field);

        if (value == null || !value.isTextual() || value.textValue().isEmpty()) {
            throw invalidEvent(field + " must be a nonempty string.");
        }

        return value.textValue();
    }

    private static void requireExactFields(
            JsonNode node,
            Set<String> expected,
            String description
    ) throws LambdaException {

        if (node == null || !node.isObject()) {
            throw invalidEvent(description + " must be a JSON object.");
        }

        Set<String> actual = new HashSet<>();
        node.fieldNames().forEachRemaining(actual::add);

        if (!actual.equals(expected)) {
            throw invalidEvent(
                    description + " must contain exactly these properties: "
                            + expected + "."
            );
        }
    }

    private static void validateBucket(String bucket, String field)
            throws LambdaException {

        if (bucket.startsWith("arn:") || bucket.startsWith("s3://")) {
            throw invalidEvent(field + " must be a bucket name, not an ARN "
                    + "or S3 URL.");
        }
    }

    private static LambdaException invalidEvent(String message) {
        return new LambdaException("INVALID_EVENT", message);
    }

    public record InputLocation(String bucket, String key) {}

    public record OutputDestination(String bucket, String prefix) {
        public String key(String filename) {
            return prefix + filename;
        }
    }
}
