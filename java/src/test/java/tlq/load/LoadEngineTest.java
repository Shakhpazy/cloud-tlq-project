package tlq.load;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.*;

class LoadEngineTest {

    private static final Path FIXTURE =
            Path.of("../tests/fixtures/sales-cleaned.expected.csv");

    private static final Path SQL_DIRECTORY = Path.of("../sql");

    @TempDir
    Path tempDirectory;

    @Test
    void loadsCleanedFixtureIntoSqlite() throws Exception {
        LoadEngine engine = new LoadEngine();
        Path database = tempDirectory.resolve("sales.sqlite");

        LoadResult result;
        try (var reader = Files.newBufferedReader(FIXTURE)) {
            result = engine.load(reader, database, SQL_DIRECTORY);
        }

        assertEquals(4, result.loadedRows());
        assertTrue(Files.exists(database));

        try (Connection connection = DriverManager.getConnection(
                "jdbc:sqlite:" + database.toAbsolutePath());
             Statement statement = connection.createStatement()) {

            try (ResultSet rows = statement.executeQuery(
                    "SELECT COUNT(*) FROM sales")) {
                assertTrue(rows.next());
                assertEquals(4, rows.getInt(1));
            }

            try (ResultSet row = statement.executeQuery(
                    "SELECT order_id, unit_price_cents, total_profit_cents "
                            + "FROM sales WHERE order_id = '0010'")) {
                assertTrue(row.next());
                assertEquals("0010", row.getString("order_id"));
                assertEquals(101, row.getLong("unit_price_cents"));
                assertEquals(102, row.getLong("total_profit_cents"));
            }

            try (ResultSet row = statement.executeQuery(
                    "SELECT total_profit_cents FROM sales "
                            + "WHERE order_id = '100002'")) {
                assertTrue(row.next());
                assertEquals(-600, row.getLong(1));
            }
        }
    }

    @Test
    void rollsBackWhenAnInsertFails() throws Exception {
        String csv = Files.readString(FIXTURE);
        String duplicateRow = csv.substring(csv.indexOf('\n') + 1)
                .lines()
                .findFirst()
                .orElseThrow();

        String invalidCsv = csv + duplicateRow + "\n";
        Path database = tempDirectory.resolve("rollback.sqlite");

        LoadEngine engine = new LoadEngine();

        assertThrows(Exception.class, () ->
                engine.load(new StringReader(invalidCsv), database, SQL_DIRECTORY));

        try (Connection connection = DriverManager.getConnection(
                "jdbc:sqlite:" + database.toAbsolutePath());
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(
                     "SELECT COUNT(*) FROM sqlite_master "
                             + "WHERE type = 'table' AND name = 'sales'")) {

            assertTrue(result.next());
            assertEquals(0, result.getInt(1));
        }
    }

    @Test
    void createsEmptyTableWhenCsvContainsOnlyHeader() throws Exception {
        String header = String.join(",",
                tlq.transform.TransformEngine.outputHeader());

        Path database = tempDirectory.resolve("empty.sqlite");

        LoadResult result = new LoadEngine().load(
                new StringReader(header + "\n"),
                database,
                SQL_DIRECTORY
        );

        assertEquals(0, result.loadedRows());

        try (Connection connection = DriverManager.getConnection(
                "jdbc:sqlite:" + database.toAbsolutePath());
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("SELECT COUNT(*) FROM sales")) {

            assertTrue(rows.next());
            assertEquals(0, rows.getInt(1));
        }
    }
}
