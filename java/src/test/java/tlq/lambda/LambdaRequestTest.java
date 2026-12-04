package tlq.lambda;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class LambdaRequestTest {

    private Map<String, Object> validEvent() {
        return new HashMap<>(Map.of(
                "contract_version", 1,
                "run_id", "demo-001",
                "stage", "transform",
                "input", Map.of(
                        "bucket", "project-bucket",
                        "key", "inputs/sales.csv"
                ),
                "output", Map.of(
                        "bucket", "project-bucket",
                        "prefix", "runs/demo-001/java/"
                )
        ));
    }

    @Test
    void acceptsValidTransformRequest() throws Exception {
        LambdaRequest request = LambdaRequest.parse(
                validEvent(),
                "transform"
        );

        assertEquals(1, request.contractVersion());
        assertEquals("demo-001", request.runId());
        assertEquals("transform", request.stage());
        assertEquals("inputs/sales.csv", request.input().key());
        assertEquals(
                "runs/demo-001/java/cleaned.csv",
                request.output().key("cleaned.csv")
        );
    }

    @Test
    void rejectsWrongStage() {
        LambdaException exception = assertThrows(
                LambdaException.class,
                () -> LambdaRequest.parse(validEvent(), "load")
        );

        assertEquals("INVALID_EVENT", exception.code());
    }

    @Test
    void rejectsWrongOutputPrefix() {
        Map<String, Object> event = validEvent();
        event.put("output", Map.of(
                "bucket", "project-bucket",
                "prefix", "runs/demo-001/python/"
        ));

        LambdaException exception = assertThrows(
                LambdaException.class,
                () -> LambdaRequest.parse(event, "transform")
        );

        assertEquals("INVALID_EVENT", exception.code());
    }

    @Test
    void rejectsUnexpectedRequestProperty() {
        Map<String, Object> event = validEvent();
        event.put("extra", "not allowed");

        LambdaException exception = assertThrows(
                LambdaException.class,
                () -> LambdaRequest.parse(event, "transform")
        );

        assertEquals("INVALID_EVENT", exception.code());
    }

    @Test
    void rejectsInputOutputCollision() {
        Map<String, Object> event = validEvent();
        event.put("input", Map.of(
                "bucket", "project-bucket",
                "key", "runs/demo-001/java/cleaned.csv"
        ));

        LambdaException exception = assertThrows(
                LambdaException.class,
                () -> LambdaRequest.parse(event, "transform")
        );

        assertEquals("INVALID_EVENT", exception.code());
    }
}
