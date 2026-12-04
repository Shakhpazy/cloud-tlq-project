package tlq.lambda;

import tlq.query.QueryArtifactWriter;
import tlq.query.QueryEngine;
import tlq.query.QueryResult;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.sql.SQLException;

public class QueryLambdaHandler extends LambdaHandlerSupport {

    public QueryLambdaHandler() {
        super("query");
    }

    QueryLambdaHandler(ObjectStorage storage) {
        super("query", storage);
    }

    @Override
    protected Map<String, Object> process(
            LambdaRequest request,
            LambdaConfig config,
            Path workDirectory
    ) throws LambdaException, IOException {

        Path databasePath = workDirectory.resolve("sales.sqlite");
        Path resultsPath = workDirectory.resolve("query-results.json");

        download(request, databasePath);

        QueryResult result;

        try {
            result = new QueryEngine().execute(
                    databasePath,
                    config.sqlDirectory().resolve("queries")
            );

        } catch (QueryEngine.QueryException | SQLException exception) {
            throw new LambdaException(
                    "QUERY_ERROR",
                    exception.getMessage()
            );
        } catch (IOException exception) {
            throw new LambdaException(
                    "QUERY_ERROR",
                    "The database or SQL query files could not be read."
            );
        }

        new QueryArtifactWriter().write(result, resultsPath);

        upload(
                request,
                "query-results.json",
                resultsPath,
                "application/json"
        );

        Map<String, Object> counts = new LinkedHashMap<>();
        counts.put("queries_executed", result.queriesExecuted());

        return LambdaResponses.success(
                request,
                config.implementation(),
                "query-results.json",
                counts,
                null
        );
    }
}
