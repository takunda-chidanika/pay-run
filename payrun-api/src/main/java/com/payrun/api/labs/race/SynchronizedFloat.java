package com.payrun.api.labs.race;

import java.math.BigDecimal;

/** Fix 1: the read and the write happen under one lock, so no thread can get in between. */
class SynchronizedFloat implements FloatAccount {

    private BigDecimal balance;

    SynchronizedFloat(BigDecimal opening) {
        this.balance = opening;
    }

    @Override
    public synchronized void deduct(BigDecimal amount) {
        balance = balance.subtract(amount);
    }

    /** Locked too. Without it, a thread could keep seeing an old balance. */
    @Override
    public synchronized BigDecimal balance() {
        return balance;
    }
}
