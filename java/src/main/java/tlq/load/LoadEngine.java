package tlq.load;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import tlq.transform.TransformEngine;

import java.io.IOException;
import java.io.Reader;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

public class LoadEngine {

    private static final String[] INSERT_VALUES = {
            "order_id", "region", "country", "item_type",
            "sales_channel", "order_priority", "order_date",
            "ship_date", "units_sold", "unit_price_cents",
            "unit_cost_cents", "total_revenue_cents",
            "total_cost_cents", "total_profit_cents",
            "shipping_days"
    };

    private static final String INSERT_SQL = String.join(", ",
            "INSERT INTO sales (" + String.join(", ", INSERT_VALUES)
                    + ") VALUES ("
                    + String.join(", ", java.util.Collections.nCopies(15, "?"))
                    + ")"
    );

    private final CSVFormat csvFormat = CSVFormat.DEFAULT.builder()
            .setIgnoreEmptyLines(true)
            .get();

    public LoadResult load(Reader input, Path databasePath, Path sqlDirectory)
            throws IOException, SQLException, LoadException {

        List<CSVRecord> records;

        try (CSVParser parser = CSVParser.parse(input, csvFormat)) {
            records = parser.getRecords();
        }

        if (records.isEmpty()) {
            throw new LoadException("The cleaned CSV is empty.");
        }

        validateHeader(records.get(0));

        Files.createDirectories(databasePath.toAbsolutePath().getParent());
        Files.deleteIfExists(databasePath);

        Path schemaPath = sqlDirectory.resolve("schema.sql");
        Path insertPath = sqlDirectory.resolve("insert-sale.sql");

        if (!Files.isRegularFile(schemaPath) || !Files.isRegularFile(insertPath)) {
            throw new IOException("Required SQL files were not found in: " + sqlDirectory);
        }

        String schemaSql = Files.readString(schemaPath);
        String insertSql = Files.readString(insertPath);

        int loadedRows = 0;
        String jdbcUrl = "jdbc:sqlite:" + databasePath.toAbsolutePath();

        try (Connection connection = DriverManager.getConnection(jdbcUrl)) {
            connection.setAutoCommit(false);

            try {
                applySchema(connection, schemaSql);

                try (PreparedStatement insert = connection.prepareStatement(insertSql)) {
                    for (int i = 1; i < records.size(); i++) {
                        CSVRecord record = records.get(i);

                        if (record.size() != 15) {
                            throw new LoadException(
                                    "Data record " + i + " has " + record.size()
                                            + " fields; expected 15."
                            );
                        }

                        insertRecord(insert, record, i);
                        loadedRows++;
                    }
                }

                connection.commit();
            } catch (Exception e) {
                connection.rollback();

                if (e instanceof LoadException loadException) {
                    throw loadException;
                }
                if (e instanceof SQLException sqlException) {
                    throw sqlException;
                }
                if (e instanceof RuntimeException runtimeException) {
                    throw runtimeException;
                }
                throw new LoadException("Unable to load the cleaned CSV.", e);
            }
        }

        return new LoadResult(loadedRows);
    }

    private void validateHeader(CSVRecord header) throws LoadException {
        List<String> actual = new ArrayList<>();
        for (String field : header) {
            actual.add(field);
        }

        if (!actual.equals(TransformEngine.outputHeader())) {
            throw new LoadException("The cleaned CSV header does not match the expected header.");
        }
    }

    private void applySchema(Connection connection, String schemaSql)
            throws SQLException {

        try (Statement statement = connection.createStatement()) {
            for (String sql : schemaSql.split(";")) {
                String trimmed = sql.trim();
                if (!trimmed.isEmpty()) {
                    statement.execute(trimmed);
                }
            }
        }
    }

    private void insertRecord(
            PreparedStatement insert,
            CSVRecord row,
            int dataRow
    ) throws LoadException, SQLException {

        try {
            String region = requiredText(row.get(0));
            String country = requiredText(row.get(1));
            String itemType = requiredText(row.get(2));
            String salesChannel = row.get(3);
            String priority = row.get(4);
            LocalDate orderDate = parseDate(row.get(5));
            String orderId = row.get(6);
            LocalDate shipDate = parseDate(row.get(7));

            if (!orderId.matches("[0-9]+")) {
                throw new LoadException("Invalid order ID.");
            }
            if (!salesChannel.equals("Online") && !salesChannel.equals("Offline")) {
                throw new LoadException("Invalid sales channel.");
            }
            if (!List.of("C", "H", "M", "L").contains(priority)) {
                throw new LoadException("Invalid order priority.");
            }
            if (shipDate.isBefore(orderDate)) {
                throw new LoadException("Ship date is before order date.");
            }

            long units = parseNonnegativeLong(row.get(8));
            long unitPrice = toCents(row.get(9), false);
            long unitCost = toCents(row.get(10), false);
            long revenue = toCents(row.get(11), false);
            long cost = toCents(row.get(12), false);
            long profit = toCents(row.get(13), true);
            long shippingDays = parseNonnegativeLong(row.get(14));

            long expectedRevenue = Math.multiplyExact(units, unitPrice);
            long expectedCost = Math.multiplyExact(units, unitCost);
            long expectedProfit = Math.subtractExact(expectedRevenue, expectedCost);
            long expectedShippingDays = ChronoUnit.DAYS.between(orderDate, shipDate);

            if (revenue != expectedRevenue || cost != expectedCost
                    || profit != expectedProfit
                    || shippingDays != expectedShippingDays) {
                throw new LoadException("Calculated values do not match the cleaned record.");
            }

            insert.setString(1, orderId);
            insert.setString(2, region);
            insert.setString(3, country);
            insert.setString(4, itemType);
            insert.setString(5, salesChannel);
            insert.setString(6, priority);
            insert.setString(7, orderDate.toString());
            insert.setString(8, shipDate.toString());
            insert.setLong(9, units);
            insert.setLong(10, unitPrice);
            insert.setLong(11, unitCost);
            insert.setLong(12, revenue);
            insert.setLong(13, cost);
            insert.setLong(14, profit);
            insert.setLong(15, shippingDays);

            insert.executeUpdate();

        } catch (ArithmeticException | NumberFormatException | DateTimeParseException e) {
            throw new LoadException("Invalid or out-of-range value in data record "
                    + dataRow + ".", e);
        } catch (LoadException e) {
            throw new LoadException("Invalid data record " + dataRow + ": "
                    + e.getMessage(), e);
        }
    }

    private String requiredText(String value) throws LoadException {
        if (value == null || value.isEmpty()) {
            throw new LoadException("A required text field is empty.");
        }
        return value;
    }

    private LocalDate parseDate(String value) throws LoadException {
        try {
            if (!value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
                throw new LoadException("Date must use YYYY-MM-DD format.");
            }
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw new LoadException("Invalid calendar date.", e);
        }
    }

    private long parseNonnegativeLong(String value) {
        if (!value.matches("[0-9]+")) {
            throw new NumberFormatException("Expected nonnegative integer.");
        }
        return Long.parseLong(value);
    }

    private long toCents(String value, boolean allowNegative) {
        if (!(allowNegative
                ? value.matches("-?[0-9]+(?:\\.[0-9]{1,2})?")
                : value.matches("[0-9]+(?:\\.[0-9]{1,2})?"))) {
            throw new NumberFormatException("Invalid monetary value.");
        }

        return new BigDecimal(value)
                .setScale(2, RoundingMode.UNNECESSARY)
                .movePointRight(2)
                .longValueExact();
    }

    public static class LoadException extends Exception {
        public LoadException(String message) {
            super(message);
        }

        public LoadException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
