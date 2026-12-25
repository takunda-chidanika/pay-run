package com.payrun.api.labs.deadlock;

import java.math.BigDecimal;

/**
 * Fix 1: always lock the lower id first, whichever way the money goes. A deadlock needs a
 * circle of waiting threads, and one global order makes a circle impossible.
 */
class OrderedTransfers implements Transfers {

    @Override
    public void transfer(Account from, Account to, BigDecimal amount) {
        Account first = from.id < to.id ? from : to;
        Account second = first == from ? to : from;
        synchronized (first) {
            synchronized (second) {
                Account.move(from, to, amount);
            }
        }
    }
}
