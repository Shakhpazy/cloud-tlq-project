package tlq.lambda;

import java.util.LinkedHashMap;
import java.util.Map;

public final class LambdaResponses {

    private LambdaResponses() {}

    public static Map<String, Object> success(
            LambdaRequest request,
            String implementation,
            String outputFilename,
            Map<String, Object> counts,
            String diagnosticsFilename
    ) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("contract_version", 1);
        response.put("run_id", request.runId());
        response.put("implementation", implementation);
        response.put("stage", request.stage());
        response.put("status", "ok");
        response.put("output", objectReference(
                request.output().bucket(),
                request.output().key(outputFilename)
        ));

        if (diagnosticsFilename != null) {
            response.put("diagnostics", objectReference(
                    request.output().bucket(),
                    request.output().key(diagnosticsFilename)
            ));
        }

        response.put("counts", counts);
        return response;
    }

    public static Map<String, Object> error(
            String runId,
            String implementation,
            String stage,
            String code,
            String message
    ) {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("code", code);
        error.put("message", message);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("contract_version", 1);
        response.put("run_id", runId);
        response.put("implementation", implementation);
        response.put("stage", stage);
        response.put("status", "error");
        response.put("error", error);

        return response;
    }

    private static Map<String, Object> objectReference(
            String bucket,
            String key
    ) {
        Map<String, Object> reference = new LinkedHashMap<>();
        reference.put("bucket", bucket);
        reference.put("key", key);
        return reference;
    }
}
