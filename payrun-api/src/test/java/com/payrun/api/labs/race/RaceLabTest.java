package com.payrun.api.labs.race;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.FieldSource;

/** Remove @Disabled when you start on the fixes. Delete a line from FIXES to skip that one. */
@Disabled("Lab 1: waiting for the fixes")
class RaceLabTest {

    static final List<Function<BigDecimal, FloatAccount>> FIXES = List.of(
            SynchronizedFloat::new,
            LockedFloat::new,
            AtomicFloat::new);

    @ParameterizedTest
    @FieldSource("FIXES")
    void noMoneyVanishes(Function<BigDecimal, FloatAccount> fix) throws InterruptedException {
        // One lucky run proves little, so try several.
        for (int run = 0; run < 20; run++) {
            assertThat(RaceLab.run(fix.apply(RaceLab.OPENING))).isEqualByComparingTo("0.00");
        }
    }
}
