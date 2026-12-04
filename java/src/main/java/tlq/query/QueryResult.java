package tlq.query;

import java.util.List;
import java.util.Map;

public record QueryResult(
        Map<String, List<Map<String, Object>>> results
) {
    public int queriesExecuted() {
        return results.size();
    }
}
