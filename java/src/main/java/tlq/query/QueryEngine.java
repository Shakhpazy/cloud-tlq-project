package tlq.query;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

public class QueryEngine {

    public QueryResult execute(Path databasePath, Path queryDirectory)
            throws IOException, SQLException, QueryException {

        if (!Files.isRegularFile(databasePath)) {
            throw new QueryException("SQLite database file was not found.");
        }

        if (!Files.isDirectory(queryDirectory)) {
            throw new QueryException("SQL query directory was not found.");
        }

        List<Path> queryFiles;
        try (Stream<Path> files = Files.list(queryDirectory)) {
            queryFiles = files
                    .filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".sql"))
                    .sorted((a, b) -> a.getFileName().toString()
                            .compareTo(b.getFileName().toString()))
                    .toList();
        }

        if (queryFiles.size() != 5) {
            throw new QueryException(
                    "Expected exactly five SQL query files, found "
                            + queryFiles.size() + "."
            );
        }

        Map<String, List<Map<String, Object>>> results =
                new LinkedHashMap<>();

        try (Connection connection = DriverManager.getConnection(
                "jdbc:sqlite:" + databasePath.toAbsolutePath())) {

            for (Path queryFile : queryFiles) {
                String sql = Files.readString(queryFile);
                String filename = queryFile.getFileName().toString();
                String queryId = filename.substring(0, filename.length() - 4);


                List<Map<String, Object>> rows =
                        executeSingleQuery(connection, sql);

                results.put(queryId, rows);
            }
        }

        return new QueryResult(results);
    }

    private List<Map<String, Object>> executeSingleQuery(
            Connection connection,
            String sql
    ) throws SQLException {

        List<Map<String, Object>> rows = new ArrayList<>();

        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {

            ResultSetMetaData metadata = resultSet.getMetaData();
            int columnCount = metadata.getColumnCount();

            while (resultSet.next()) {
                Map<String, Object> row = new LinkedHashMap<>();

                for (int column = 1; column <= columnCount; column++) {
                    String columnName = metadata.getColumnLabel(column);
                    Object value = resultSet.getObject(column);

                    row.put(columnName, value);
                }

                rows.add(row);
            }
        }

        return rows;
    }

    public static class QueryException extends Exception {
        public QueryException(String message) {
            super(message);
        }

        public QueryException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
