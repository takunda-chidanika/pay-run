package com.payrun.api.labs.race;

import java.math.BigDecimal;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Fix 2: the same idea with an explicit lock. It is worth the extra code only when you need
 * what synchronized cannot do, such as tryLock with a timeout.
 */
class LockedFloat implements FloatAccount {

    private final ReentrantLock lock = new ReentrantLock();
    private BigDecimal balance;

    LockedFloat(BigDecimal opening) {
        this.balance = opening;
    }

    @Override
    public void deduct(BigDecimal amount) {
        lock.lock();
        try {
            balance = balance.subtract(amount);
        } finally {
            // Unlike synchronized, nothing releases this for us. Without finally, one
            // exception would leave every other thread waiting for ever.
            lock.unlock();
        }
    }

    @Override
    public BigDecimal balance() {
        lock.lock();
        try {
            return balance;
        } finally {
            lock.unlock();
        }
    }
}
