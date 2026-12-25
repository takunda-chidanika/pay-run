package com.payrun.api.labs.race;

import java.math.BigDecimal;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Fix 3: no lock. The whole deduction is one atomic operation on a number of cents.
 * Calling get() and then set() would bring the race back.
 */
class AtomicFloat implements FloatAccount {

    private final AtomicLong cents;

    AtomicFloat(BigDecimal opening) {
        this.cents = new AtomicLong(toCents(opening));
    }

    @Override
    public void deduct(BigDecimal amount) {
        cents.addAndGet(-toCents(amount));
    }

    @Override
    public BigDecimal balance() {
        return BigDecimal.valueOf(cents.get(), 2);
    }

    /** Throws if there is a fraction of a cent, instead of quietly dropping it. */
    private static long toCents(BigDecimal amount) {
        return amount.movePointRight(2).longValueExact();
    }
}
