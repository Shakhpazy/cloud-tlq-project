package tlq.transform;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;

import java.io.IOException;
import java.io.Reader;
import java.io.PushbackReader;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class TransformEngine {

    private static final List<String> EXPECTED_HEADER = List.of(
            "Region", "Country", "Item Type", "Sales Channel",
            "Order Priority", "Order Date", "Order ID", "Ship Date",
            "Units Sold", "Unit Price", "Unit Cost", "Total Revenue",
            "Total Cost", "Total Profit"
    );

    private static final List<String> OUTPUT_HEADER = List.of(
            "Region", "Country", "Item Type", "Sales Channel",
            "Order Priority", "Order Date", "Order ID", "Ship Date",
            "Units Sold", "Unit Price", "Unit Cost", "Total Revenue",
            "Total Cost", "Total Profit", "Shipping Days"
    );

    private static final DateTimeFormatter INPUT_DATE_FORMAT =
            DateTimeFormatter.ofPattern("M/d/uuuu", Locale.ROOT)
                    .withResolverStyle(ResolverStyle.STRICT);

    private static final String UNSIGNED_NUMBER = "\\d+(?:\\.\\d+)?";
    private static final String SIGNED_NUMBER = "-?\\d+(?:\\.\\d+)?";

    private final CSVFormat inputFormat = CSVFormat.DEFAULT.builder()
            .setIgnoreEmptyLines(true)
            .get();

    public TransformResult transform(Reader input)
            throws IOException, InputFormatException {

        List<CSVRecord> records;

        // The CSV contract permits an optional UTF-8 BOM.
        PushbackReader csvReader = new PushbackReader(input, 1);
        int firstCharacter = csvReader.read();

        if (firstCharacter != 0xFEFF && firstCharacter != -1) {
            csvReader.unread(firstCharacter);
        }

        try (CSVParser parser = CSVParser.parse(csvReader, inputFormat)) {
            records = parser.getRecords();
        }

        if (records.isEmpty()) {
            throw new InputFormatException("The CSV file is empty.");
        }

        validateHeader(records.get(0));

        List<RowData> validRows = new ArrayList<>();
        List<TransformResult.Diagnostic> diagnostics = new ArrayList<>();
        int inputRows = 0;
        int duplicateRows = 0;

        Set<List<String>> seenRows = new HashSet<>();

        for (int i = 1; i < records.size(); i++) {
            CSVRecord record = records.get(i);
            inputRows++;

            if (record.size() != EXPECTED_HEADER.size()) {
                throw new InputFormatException(
                        "Data record " + inputRows
                                + " has " + record.size()
                                + " fields; expected 14."
                );
            }

            List<String> fields = new ArrayList<>();
            for (String value : record) {
                fields.add(trimContractWhitespace(value));
            }

            String validationError = validateRow(fields);

            if (validationError != null) {
                diagnostics.add(new TransformResult.Diagnostic(
                        inputRows, validationError
                ));
                continue;
            }

            List<String> identity = List.copyOf(fields);

            if (!seenRows.add(identity)) {
                diagnostics.add(new TransformResult.Diagnostic(
                        inputRows, "DUPLICATE_RECORD"
                ));
                duplicateRows++;
                continue;
            }

            validRows.add(new RowData(inputRows, fields));
        }

        // Find Order IDs that appear in multiple distinct valid records.
        Map<String, List<RowData>> rowsByOrderId = new HashMap<>();

        for (RowData row : validRows) {
            String orderId = row.fields().get(6);
            rowsByOrderId.computeIfAbsent(
                    orderId, ignored -> new ArrayList<>()
            ).add(row);
        }

        Set<Integer> conflictingRows = new HashSet<>();

        for (List<RowData> sameIdRows : rowsByOrderId.values()) {
            if (sameIdRows.size() > 1) {
                for (RowData row : sameIdRows) {
                    conflictingRows.add(row.dataRow());
                    diagnostics.add(new TransformResult.Diagnostic(
                            row.dataRow(), "CONFLICTING_ORDER_ID"
                    ));
                }
            }
        }

        List<List<String>> cleanedRows = new ArrayList<>();

        for (RowData row : validRows) {
            if (!conflictingRows.contains(row.dataRow())) {
                cleanedRows.add(cleanRow(row.fields()));
            }
        }

        // Diagnostics must follow the original input order.
        diagnostics.sort(
                (a, b) -> Integer.compare(a.dataRow(), b.dataRow())
        );

        int rejectedRows = (int) diagnostics.stream()
                .filter(d -> !d.reason().equals("DUPLICATE_RECORD"))
                .count();

        return new TransformResult(
                cleanedRows,
                diagnostics,
                inputRows,
                duplicateRows,
                rejectedRows
        );
    }

    private void validateHeader(CSVRecord header)
            throws InputFormatException {

        if (header.size() != EXPECTED_HEADER.size()) {
            throw new InputFormatException(
                    "CSV header must contain exactly 14 columns."
            );
        }

        for (int i = 0; i < EXPECTED_HEADER.size(); i++) {
            if (!EXPECTED_HEADER.get(i).equals(header.get(i))) {
                throw new InputFormatException(
                        "CSV header does not match the required column order."
                );
            }
        }
    }

    private String validateRow(List<String> fields) {
        // 1. Missing required fields
        for (String field : fields) {
            if (field.isEmpty()) {
                return "MISSING_REQUIRED";
            }
        }

        // 2. Invalid categories
        if (!Set.of("Online", "Offline").contains(fields.get(3))
                || !Set.of("C", "H", "M", "L").contains(fields.get(4))) {
            return "INVALID_CATEGORY";
        }

        // 3. Invalid Order ID
        if (!fields.get(6).matches("[0-9]+")) {
            return "INVALID_ORDER_ID";
        }

        // 4. Invalid dates
        LocalDate orderDate;
        LocalDate shipDate;

        try {
            orderDate = parseDate(fields.get(5));
            shipDate = parseDate(fields.get(7));
        } catch (DateTimeParseException | NumberFormatException e) {
            return "INVALID_DATE";
        }

        // 5. Invalid numbers
        if (!fields.get(8).matches("[0-9]+")
                || !fields.get(9).matches(UNSIGNED_NUMBER)
                || !fields.get(10).matches(UNSIGNED_NUMBER)
                || !fields.get(11).matches(UNSIGNED_NUMBER)
                || !fields.get(12).matches(UNSIGNED_NUMBER)
                || !fields.get(13).matches(SIGNED_NUMBER)) {
            return "INVALID_NUMBER";
        }

        try {
            new BigInteger(fields.get(8));
            new BigDecimal(fields.get(9));
            new BigDecimal(fields.get(10));
            new BigDecimal(fields.get(11));
            new BigDecimal(fields.get(12));
            new BigDecimal(fields.get(13));
        } catch (NumberFormatException e) {
            return "INVALID_NUMBER";
        }

        // 6. Ship date cannot be before order date
        if (shipDate.isBefore(orderDate)) {
            return "SHIP_BEFORE_ORDER";
        }

        return null;
    }

    private LocalDate parseDate(String value) {
        // Require one- or two-digit month/day and a four-digit year.
        if (!value.matches("[0-9]{1,2}/[0-9]{1,2}/[0-9]{4}")) {
            throw new DateTimeParseException(
                    "Date must use M/d/yyyy format.", value, 0
            );
        }

        LocalDate date = LocalDate.parse(value, INPUT_DATE_FORMAT);

        if (date.getYear() < 1 || date.getYear() > 9999) {
            throw new DateTimeParseException(
                    "Year must be between 0001 and 9999.", value, 0
            );
        }

        return date;
    }

    private List<String> cleanRow(List<String> fields) {
        BigInteger units = new BigInteger(fields.get(8));

        BigDecimal unitPrice = new BigDecimal(fields.get(9))
                .setScale(2, RoundingMode.HALF_UP);

        BigDecimal unitCost = new BigDecimal(fields.get(10))
                .setScale(2, RoundingMode.HALF_UP);

        BigDecimal revenue = unitPrice.multiply(new BigDecimal(units))
                .setScale(2, RoundingMode.HALF_UP);

        BigDecimal cost = unitCost.multiply(new BigDecimal(units))
                .setScale(2, RoundingMode.HALF_UP);

        BigDecimal profit = revenue.subtract(cost)
                .setScale(2, RoundingMode.HALF_UP);

        LocalDate orderDate = parseDate(fields.get(5));
        LocalDate shipDate = parseDate(fields.get(7));

        long shippingDays = ChronoUnit.DAYS.between(orderDate, shipDate);

        List<String> cleaned = new ArrayList<>(fields);

        cleaned.set(5, orderDate.toString());
        cleaned.set(7, shipDate.toString());
        cleaned.set(8, units.toString());
        cleaned.set(9, unitPrice.toPlainString());
        cleaned.set(10, unitCost.toPlainString());
        cleaned.set(11, revenue.toPlainString());
        cleaned.set(12, cost.toPlainString());
        cleaned.set(13, profit.toPlainString());
        cleaned.add(Long.toString(shippingDays));

        return cleaned;
    }

    private String trimContractWhitespace(String value) {
        int start = 0;
        int end = value.length();

        while (start < end && isContractWhitespace(value.charAt(start))) {
            start++;
        }

        while (end > start && isContractWhitespace(value.charAt(end - 1))) {
            end--;
        }

        return value.substring(start, end);
    }

    private boolean isContractWhitespace(char c) {
        return c == ' ' || c == '\t' || c == '\r' || c == '\n';
    }

    public static List<String> outputHeader() {
        return OUTPUT_HEADER;
    }

    private record RowData(int dataRow, List<String> fields) {}

    public static class InputFormatException extends Exception {
        public InputFormatException(String message) {
            super(message);
        }
    }
}
