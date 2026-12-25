package com.payrun.api.labs.race;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.FieldSource;

class RaceLabTest {

    static final List<Function<BigDecimal, FloatAccount>> FIXES = List.of(
            SynchronizedFloat::new,
            LockedFloat::new,
            AtomicFloat::new);

    @ParameterizedTest
    @FieldSource("FIXES")
    void noMoneyVanishes(Function<BigDecimal, FloatAccount> fix) throws InterruptedException {
        // The broken version gave the right answer in 1 of our 10 runs, so one pass proves little.
        for (int run = 0; run < 20; run++) {
            assertThat(RaceLab.run(fix.apply(RaceLab.OPENING))).isEqualByComparingTo("0.00");
        }
    }
}
