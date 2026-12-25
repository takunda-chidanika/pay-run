package com.payrun.api.labs.deadlock;

import static org.assertj.core.api.Assertions.assertThat;

import com.payrun.api.labs.deadlock.DeadlockLab.Outcome;
import java.util.List;
import java.util.function.Supplier;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.FieldSource;

class DeadlockLabTest {

    static final List<Supplier<Transfers>> FIXES = List.of(OrderedTransfers::new, TryLockTransfers::new);

    @ParameterizedTest
    @FieldSource("FIXES")
    void oppositeTransfersFinishAndKeepTheMoney(Supplier<Transfers> fix) throws InterruptedException {
        Outcome outcome = DeadlockLab.run(fix.get());

        assertThat(outcome.finished()).isTrue();
        // The same number of $1 transfers went each way.
        assertThat(outcome.balanceA()).isEqualByComparingTo(DeadlockLab.OPENING);
        assertThat(outcome.balanceB()).isEqualByComparingTo(DeadlockLab.OPENING);
    }
}
