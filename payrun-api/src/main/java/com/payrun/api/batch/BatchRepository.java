package com.payrun.api.batch;

import com.payrun.api.ledger.PaymentStatus;
import java.time.OffsetDateTime;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class BatchRepository {

    public record BatchView(
            long id,
            long accountId,
            String engine,
            BatchStatus status,
            int total,
            Map<PaymentStatus, Integer> payments,
            OffsetDateTime createdAt,
            OffsetDateTime startedAt,
            OffsetDateTime finishedAt) {
    }

    private final JdbcTemplate jdbc;

    public BatchRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long create(long accountId, String engine) {
        return jdbc.queryForObject(
                "INSERT INTO batch (account_id, engine, status) VALUES (?, ?, 'QUEUED') RETURNING id",
                Long.class, accountId, engine);
    }

    public void setTotal(long id, int total) {
        jdbc.update("UPDATE batch SET total = ? WHERE id = ?", total, id);
    }

    public void start(long id) {
        jdbc.update("UPDATE batch SET status = 'RUNNING', started_at = now() WHERE id = ?", id);
    }

    /** Writes the totals once, at the end. Updating them per payment would make every worker wait for this row. */
    public void finish(long id, BatchStatus status) {
        jdbc.update("""
                UPDATE batch SET status = ?, finished_at = now(),
                    succeeded = (SELECT count(*) FROM payment WHERE batch_id = batch.id AND status = 'SUCCEEDED'),
                    failed    = (SELECT count(*) FROM payment WHERE batch_id = batch.id AND status = 'FAILED')
                WHERE id = ?""", status.name(), id);
    }

    public Optional<BatchView> find(long id) {
        Map<PaymentStatus, Integer> payments = new EnumMap<>(PaymentStatus.class);
        jdbc.query("SELECT status, count(*) AS n FROM payment WHERE batch_id = ? GROUP BY status",
                rs -> {
                    payments.put(PaymentStatus.valueOf(rs.getString("status")), rs.getInt("n"));
                }, id);
        return jdbc.query("SELECT * FROM batch WHERE id = ?",
                (rs, n) -> new BatchView(
                        rs.getLong("id"),
                        rs.getLong("account_id"),
                        rs.getString("engine"),
                        BatchStatus.valueOf(rs.getString("status")),
                        rs.getInt("total"),
                        payments,
                        rs.getObject("created_at", OffsetDateTime.class),
                        rs.getObject("started_at", OffsetDateTime.class),
                        rs.getObject("finished_at", OffsetDateTime.class)),
                id).stream().findFirst();
    }
}
