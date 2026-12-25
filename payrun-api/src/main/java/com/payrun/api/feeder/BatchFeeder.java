package com.payrun.api.feeder;

import com.payrun.api.PayRunProperties;
import com.payrun.api.engine.PaymentBatch;
import com.payrun.api.ledger.Payment;
import jakarta.annotation.PreDestroy;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Reads unfinished payments from the database into a batch's queue, on its own thread.
 *
 * <p>It reads short pages by id. A single open cursor would need a transaction, and so a
 * connection, for the whole life of the batch.
 */
@Component
public class BatchFeeder {

    private final JdbcTemplate jdbc;
    private final int pageSize;
    private final ExecutorService executor =
            Executors.newSingleThreadExecutor(Thread.ofPlatform().name("payrun-feeder").factory());

    public BatchFeeder(JdbcTemplate jdbc, PayRunProperties properties) {
        this.jdbc = jdbc;
        this.pageSize = properties.feederPageSize();
    }

    /** Cancel the returned future with interruption if the workers stop early. */
    public Future<?> start(PaymentBatch batch) {
        return executor.submit(() -> {
            try {
                feed(batch);
            } catch (InterruptedException e) {
                // The runner has stopped the batch, so nobody is waiting for an end marker.
                Thread.currentThread().interrupt();
            }
        });
    }

    private void feed(PaymentBatch batch) throws InterruptedException {
        try {
            long lastId = 0;
            List<Payment> page;
            do {
                page = readPage(batch.id(), lastId);
                for (Payment payment : page) {
                    if (batch.isCancelled()) {
                        batch.end();
                        return;
                    }
                    batch.put(payment);
                    lastId = payment.id();
                }
            } while (page.size() == pageSize);
            batch.end();
        } catch (RuntimeException e) {
            batch.endWithFailure(e);
        }
    }

    private List<Payment> readPage(long batchId, long afterId) {
        return jdbc.query("""
                SELECT p.id, p.batch_id, b.account_id, p.recipient, p.amount, p.idempotency_key
                FROM payment p JOIN batch b ON b.id = p.batch_id
                WHERE p.batch_id = ? AND p.status IN ('PENDING', 'RESERVED', 'SENT', 'UNKNOWN') AND p.id > ?
                ORDER BY p.id LIMIT ?""",
                (rs, n) -> new Payment(
                        rs.getLong("id"),
                        rs.getLong("batch_id"),
                        rs.getLong("account_id"),
                        rs.getString("recipient"),
                        rs.getBigDecimal("amount"),
                        rs.getObject("idempotency_key", UUID.class)),
                batchId, afterId, pageSize);
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }
}
