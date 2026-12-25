package com.payrun.api.ledger;

import com.payrun.api.ledger.Reconciliation.AccountTotals;
import com.payrun.api.ledger.Reconciliation.Totals;
import java.util.EnumMap;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReconciliationService {

    private final JdbcTemplate jdbc;

    public ReconciliationService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * REPEATABLE READ gives all the queries one snapshot. Under READ COMMITTED each query
     * sees newer commits than the last, and a running batch would look unbalanced.
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Reconciliation reconcile(long batchId, long accountId) {
        AccountTotals account = jdbc.queryForObject("""
                SELECT a.balance, l.opening, l.paid, l.reserved AS ledger_reserved, p.succeeded, p.reserved
                FROM account a,
                     (SELECT coalesce(sum(amount) FILTER (WHERE type = 'OPENING'), 0) AS opening,
                             coalesce(sum(amount) FILTER (WHERE type = 'SETTLE'), 0)  AS paid,
                             coalesce(sum(CASE type WHEN 'RESERVE' THEN amount
                                                    WHEN 'SETTLE'  THEN -amount
                                                    WHEN 'RELEASE' THEN -amount END), 0) AS reserved
                      FROM ledger_entry WHERE account_id = ?) l,
                     (SELECT coalesce(sum(amount) FILTER (WHERE p.status = 'SUCCEEDED'), 0) AS succeeded,
                             coalesce(sum(amount) FILTER (WHERE p.status IN ('RESERVED', 'SENT', 'UNKNOWN')), 0) AS reserved
                      FROM payment p JOIN batch b ON b.id = p.batch_id WHERE b.account_id = ?) p
                WHERE a.id = ?""",
                (rs, n) -> new AccountTotals(
                        rs.getBigDecimal("opening"),
                        rs.getBigDecimal("balance"),
                        rs.getBigDecimal("succeeded"),
                        rs.getBigDecimal("reserved"),
                        rs.getBigDecimal("paid"),
                        rs.getBigDecimal("ledger_reserved")),
                accountId, accountId, accountId);

        Map<PaymentStatus, Totals> batch = new EnumMap<>(PaymentStatus.class);
        jdbc.query("SELECT status, count(*) AS n, sum(amount) AS amount FROM payment WHERE batch_id = ? GROUP BY status",
                rs -> {
                    batch.put(PaymentStatus.valueOf(rs.getString("status")),
                            new Totals(rs.getInt("n"), rs.getBigDecimal("amount")));
                }, batchId);

        return new Reconciliation(batchId, account.balanced(), account, batch);
    }
}
