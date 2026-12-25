package com.payrun.api.ledger;

import java.util.Arrays;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The only class that moves money. Every method is one short transaction, so no caller
 * can hold one open during a provider call.
 *
 * <p>Two rules make it safe under any engine. Each status change names the status it
 * expects, so two workers cannot both apply it. And transactions lock the payment row
 * first and the account row last, so they cannot deadlock, and the account row that
 * every worker needs is locked for as short a time as possible.
 */
@Service
public class FloatLedger {

    private final JdbcTemplate jdbc;

    public FloatLedger(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Takes the amount from the float, or marks the payment FAILED if the float is too low. */
    @Transactional
    public boolean reserve(Payment payment) {
        move(payment, "status = 'RESERVED'", "status = 'PENDING'");
        // The check and the subtraction are one statement, so PostgreSQL's row lock covers both.
        int updated = jdbc.update("""
                UPDATE account SET balance = balance - ?, version = version + 1
                WHERE id = ? AND balance >= ?""",
                payment.amount(), payment.accountId(), payment.amount());
        if (updated == 0) {
            jdbc.update("UPDATE payment SET status = 'FAILED', last_error = 'Insufficient float' WHERE id = ?",
                    payment.id());
            return false;
        }
        record(payment, "RESERVE");
        return true;
    }

    /** Fails a payment that never reserved money. */
    @Transactional
    public void reject(Payment payment, String reason) {
        move(payment, "status = 'FAILED', last_error = ?", "status = 'PENDING'", reason);
    }

    /** Must commit before the provider call: after a crash it is the only sign the call may have happened. */
    @Transactional
    public void markSent(Payment payment) {
        move(payment, "status = 'SENT', attempts = attempts + 1", "status IN ('RESERVED', 'SENT', 'UNKNOWN')");
    }

    /** The provider may have paid, so the money stays reserved. */
    @Transactional
    public void markUnknown(Payment payment, String reason) {
        move(payment, "status = 'UNKNOWN', last_error = ?", "status = 'SENT'", reason);
    }

    @Transactional
    public void settleSucceeded(Payment payment) {
        move(payment, "status = 'SUCCEEDED', last_error = NULL", "status = 'SENT'");
        record(payment, "SETTLE");
    }

    /** Only for a definite "not paid". Returns the money to the float. */
    @Transactional
    public void settleFailed(Payment payment, String reason) {
        move(payment, "status = 'FAILED', last_error = ?", "status = 'SENT'", reason);
        record(payment, "RELEASE");
        jdbc.update("UPDATE account SET balance = balance + ?, version = version + 1 WHERE id = ?",
                payment.amount(), payment.accountId());
    }

    /**
     * Compares with lower ids only. The first of two identical rows always wins, whichever
     * worker gets there first, so every engine gives the same answer.
     */
    public boolean hasEarlierDuplicate(Payment payment) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM payment
                               WHERE batch_id = ? AND recipient = ? AND amount = ? AND id < ?)""",
                Boolean.class, payment.batchId(), payment.recipient(), payment.amount(), payment.id()));
    }

    private void move(Payment payment, String change, String expected, Object... changeArgs) {
        Object[] args = Arrays.copyOf(changeArgs, changeArgs.length + 1);
        args[changeArgs.length] = payment.id();
        int updated = jdbc.update("UPDATE payment SET " + change + " WHERE id = ? AND " + expected, args);
        if (updated != 1) {
            throw new IllegalStateException(
                    "Payment %d was not in the expected state (%s)".formatted(payment.id(), expected));
        }
    }

    private void record(Payment payment, String type) {
        jdbc.update("INSERT INTO ledger_entry (account_id, payment_id, type, amount) VALUES (?, ?, ?, ?)",
                payment.accountId(), payment.id(), type, payment.amount());
    }
}
