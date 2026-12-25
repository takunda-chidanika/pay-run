package com.payrun.api.labs.deadlock;

import java.math.BigDecimal;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Fix 2: do not wait for ever. If the second lock does not come in time, give the first one
 * back and start again. Useful when the locks cannot be put in order.
 */
class TryLockTransfers implements Transfers {

    private final AtomicLong retries = new AtomicLong();

    @Override
    public void transfer(Account from, Account to, BigDecimal amount) throws InterruptedException {
        while (!tryTransfer(from, to, amount)) {
            retries.incrementAndGet();
            // A random pause. With equal pauses, two threads could keep colliding for ever,
            // busy but getting nowhere: a livelock.
            TimeUnit.MICROSECONDS.sleep(ThreadLocalRandom.current().nextInt(1, 1_000));
        }
    }

    private boolean tryTransfer(Account from, Account to, BigDecimal amount) throws InterruptedException {
        if (!from.lock.tryLock(1, TimeUnit.MILLISECONDS)) {
            return false;
        }
        try {
            if (!to.lock.tryLock(1, TimeUnit.MILLISECONDS)) {
                return false;
            }
            try {
                Account.move(from, to, amount);
                return true;
            } finally {
                to.lock.unlock();
            }
        } finally {
            from.lock.unlock();
        }
    }

    long retries() {
        return retries.get();
    }
}
