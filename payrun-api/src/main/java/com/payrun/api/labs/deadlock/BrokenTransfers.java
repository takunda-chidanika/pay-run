package com.payrun.api.labs.deadlock;

import java.math.BigDecimal;

/** Broken on purpose: A to B and B to A take the same two locks in opposite order. */
class BrokenTransfers implements Transfers {

    @Override
    public void transfer(Account from, Account to, BigDecimal amount) {
        synchronized (from) {
            synchronized (to) {
                Account.move(from, to, amount);
            }
        }
    }
}
