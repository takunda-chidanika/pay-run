package com.payrun.api.labs.visibility;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.function.Supplier;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.FieldSource;

class VisibilityLabTest {

    static final List<Supplier<StoppableWorker>> FIXES = List.of(VolatileWorker::new, InterruptibleWorker::new);

    /** The warm-up matters: without it the JIT has not compiled the loop and the broken worker passes too. */
    @ParameterizedTest
    @FieldSource("FIXES")
    void theWorkerStopsEvenAfterItsLoopIsCompiled(Supplier<StoppableWorker> fix) throws InterruptedException {
        assertThat(VisibilityLab.run(fix.get(), VisibilityLab.WARM_UP)).isEqualTo("stopped");
    }
}
