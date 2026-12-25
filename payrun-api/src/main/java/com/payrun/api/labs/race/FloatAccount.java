package com.payrun.api.labs.race;

import java.math.BigDecimal;

/** An in-memory float. */
interface FloatAccount {

    void deduct(BigDecimal amount);

    BigDecimal balance();
}
