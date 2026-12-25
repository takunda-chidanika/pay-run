package com.payrun.api.labs.race;

import java.math.BigDecimal;

/** Correct with one thread. Broken on purpose with more. */
class BrokenFloat implements FloatAccount {

    private BigDecimal balance;

    BrokenFloat(BigDecimal opening) {
        this.balance = opening;
    }

    @Override
    public void deduct(BigDecimal amount) {
        balance = balance.subtract(amount);
    }

    @Override
    public BigDecimal balance() {
        return balance;
    }
}
