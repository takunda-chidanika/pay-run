package com.payrun.api.labs.deadlock;

import java.math.BigDecimal;

interface Transfers {

    void transfer(Account from, Account to, BigDecimal amount) throws InterruptedException;
}
