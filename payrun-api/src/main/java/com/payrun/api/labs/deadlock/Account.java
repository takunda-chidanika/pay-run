package com.payrun.api.labs.deadlock;

import java.math.BigDecimal;
import java.util.concurrent.locks.ReentrantLock;

/** An in-memory account. It has no locking of its own: that is what each Transfers version decides. */
class Account {

    final int id;
    final ReentrantLock lock = new ReentrantLock();
    private BigDecimal balance;

    Account(int id, BigDecimal opening) {
        this.id = id;
        this.balance = opening;
    }

    /** Call only while holding the locks of both accounts. */
    static void move(Account from, Account to, BigDecimal amount) {
        from.balance = from.balance.subtract(amount);
        to.balance = to.balance.add(amount);
    }

    BigDecimal balance() {
        return balance;
    }
}
