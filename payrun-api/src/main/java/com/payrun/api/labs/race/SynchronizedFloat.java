package com.payrun.api.labs.race;

import java.math.BigDecimal;

/** Lab 1 exercise: fix the float with synchronized. */
class SynchronizedFloat implements FloatAccount {

    SynchronizedFloat(BigDecimal opening) {
        throw new UnsupportedOperationException("Lab 1: SynchronizedFloat is not written yet");
    }

    @Override
    public void deduct(BigDecimal amount) {
        throw new UnsupportedOperationException();
    }

    @Override
    public BigDecimal balance() {
        throw new UnsupportedOperationException();
    }
}
