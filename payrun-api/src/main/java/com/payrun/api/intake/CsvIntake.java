package com.payrun.api.intake;

import com.payrun.api.PayRunProperties;
import com.payrun.api.batch.BatchRepository;
import com.payrun.api.feeder.BatchRunner;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Streams a file of "recipient,amount" rows into the database. The batch and all its rows
 * commit together, so a visible batch is always a complete one.
 */
@Service
public class CsvIntake {

    private static final String HEADER = "recipient,amount";
    // Stricter than BigDecimal, which also accepts "1e5" and "-3".
    private static final Pattern AMOUNT = Pattern.compile("\\d{1,15}(\\.\\d{1,2})?");
    private static final int INSERT_SIZE = 500;
    private static final int MAX_ERRORS = 20;

    private record Row(String recipient, BigDecimal amount) {
    }

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final BatchRepository batches;
    private final BatchRunner runner;
    private final long accountId;

    public CsvIntake(JdbcTemplate jdbc, TransactionTemplate transaction, BatchRepository batches,
                     BatchRunner runner, PayRunProperties properties) {
        this.jdbc = jdbc;
        this.transaction = transaction;
        this.batches = batches;
        this.runner = runner;
        this.accountId = properties.accountId();
    }

    public long receive(InputStream csv, String engine) {
        long batchId = transaction.execute(status -> save(csv, engine));
        runner.submit(batchId, engine);
        return batchId;
    }

    private long save(InputStream csv, String engine) {
        long batchId = batches.create(accountId, engine);
        List<String> errors = new ArrayList<>();
        List<Row> rows = new ArrayList<>(INSERT_SIZE);
        int total = 0;

        try (var reader = new BufferedReader(new InputStreamReader(csv, StandardCharsets.UTF_8))) {
            String header = reader.readLine();
            if (header == null || !HEADER.equals(header.strip())) {
                throw new InvalidCsvException(List.of("Line 1: expected the header " + HEADER));
            }
            String line;
            for (int number = 2; (line = reader.readLine()) != null && errors.size() < MAX_ERRORS; number++) {
                Row row = parse(line, number, errors);
                if (row == null || !errors.isEmpty()) {
                    continue;
                }
                rows.add(row);
                total++;
                if (rows.size() == INSERT_SIZE) {
                    insert(batchId, rows);
                    rows.clear();
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }

        if (total == 0 && errors.isEmpty()) {
            errors.add("The file has no payments");
        }
        if (!errors.isEmpty()) {
            throw new InvalidCsvException(errors); // rolls back everything saved so far
        }
        insert(batchId, rows);
        batches.setTotal(batchId, total);
        return batchId;
    }

    private static Row parse(String line, int number, List<String> errors) {
        String[] fields = line.split(",", -1);
        if (fields.length != 2) {
            errors.add("Line " + number + ": expected 2 fields but found " + fields.length);
            return null;
        }
        String recipient = fields[0].strip();
        String amount = fields[1].strip();
        if (recipient.isEmpty()) {
            errors.add("Line " + number + ": recipient is empty");
            return null;
        }
        if (!AMOUNT.matcher(amount).matches() || new BigDecimal(amount).signum() == 0) {
            errors.add("Line " + number + ": amount must be above zero with at most 2 decimals");
            return null;
        }
        return new Row(recipient, new BigDecimal(amount));
    }

    private void insert(long batchId, List<Row> rows) {
        jdbc.batchUpdate("INSERT INTO payment (batch_id, recipient, amount, idempotency_key) VALUES (?, ?, ?, ?)",
                rows, INSERT_SIZE, (statement, row) -> {
                    statement.setLong(1, batchId);
                    statement.setString(2, row.recipient());
                    statement.setBigDecimal(3, row.amount());
                    statement.setObject(4, UUID.randomUUID());
                });
    }
}
