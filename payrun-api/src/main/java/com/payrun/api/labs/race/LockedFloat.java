package com.payrun.api.labs.race;

import java.math.BigDecimal;

/** Lab 1 exercise: fix the float with a ReentrantLock. */
class LockedFloat implements FloatAccount {

    LockedFloat(BigDecimal opening) {
        throw new UnsupportedOperationException("Lab 1: LockedFloat is not written yet");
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
