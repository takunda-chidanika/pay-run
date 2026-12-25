package com.payrun.api.labs.race;

import java.math.BigDecimal;

/** Lab 1 exercise: fix the float with an AtomicLong that holds cents. */
class AtomicFloat implements FloatAccount {

    AtomicFloat(BigDecimal opening) {
        throw new UnsupportedOperationException("Lab 1: AtomicFloat is not written yet");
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
