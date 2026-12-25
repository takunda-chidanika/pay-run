package com.payrun.api.engine;

import static org.assertj.core.api.Assertions.assertThat;

import com.payrun.api.ledger.Payment;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class PaymentBatchTest {

    private static final Payment PAYMENT =
            new Payment(1, 1, 1, "263771000001", BigDecimal.TEN, UUID.randomUUID());

    @Test
    void oneEndMarkerReleasesEveryWorker() throws Exception {
        var batch = new PaymentBatch(1, 1); // the tightest queue, where putting END back could block
        try (var workers = Executors.newFixedThreadPool(8, Thread.ofPlatform().name("test-worker-", 0).factory())) {
            Callable<Optional<Payment>> next = batch::next;
            List<Future<Optional<Payment>>> waiting = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                waiting.add(workers.submit(next));
            }
            batch.end();
            for (Future<Optional<Payment>> worker : waiting) {
                assertThat(worker.get(5, TimeUnit.SECONDS)).isEmpty();
            }
        }
    }

    @Test
    void failingStopsNewWorkAndKeepsTheFirstCause() throws Exception {
        var batch = new PaymentBatch(1, 1);
        batch.put(PAYMENT);
        var first = new IllegalStateException("first");

        batch.fail(first);
        batch.fail(new IllegalStateException("second"));

        assertThat(batch.next()).isEmpty();
        assertThat(batch.failure()).isSameAs(first);
    }
}
