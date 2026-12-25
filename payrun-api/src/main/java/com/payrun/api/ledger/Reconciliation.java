package com.payrun.api.ledger;

import java.math.BigDecimal;
import java.util.Map;

/**
 * @param balanced true when opening = closing + succeeded + reserved, and the ledger
 *                 agrees with the payment states
 */
public record Reconciliation(long batchId, boolean balanced, AccountTotals account, Map<PaymentStatus, Totals> batch) {

    /** Covers every batch on the account, because they all share one float. */
    public record AccountTotals(
            BigDecimal opening,
            BigDecimal closing,
            BigDecimal succeeded,
            BigDecimal reserved,
            BigDecimal ledgerPaid,
            BigDecimal ledgerReserved) {

        boolean balanced() {
            return opening.compareTo(closing.add(succeeded).add(reserved)) == 0
                    && ledgerPaid.compareTo(succeeded) == 0
                    && ledgerReserved.compareTo(reserved) == 0;
        }
    }

    public record Totals(int count, BigDecimal amount) {
    }
}
