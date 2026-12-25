package com.payrun.provider;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

class PaymentStoreTest {

    @Test
    void simultaneousCallsWithOneKeyPayOnce() throws Exception {
        int callers = 50;
        var store = new PaymentStore();
        var barrier = new CyclicBarrier(callers);
        var factory = Thread.ofPlatform().name("test-caller-", 0).factory();

        Set<String> references = new HashSet<>();
        try (var pool = Executors.newFixedThreadPool(callers, factory)) {
            List<Future<String>> calls = new ArrayList<>();
            for (int i = 0; i < callers; i++) {
                calls.add(pool.submit(() -> {
                    barrier.await();
                    store.recordCall("key-1");
                    return store.pay("key-1", "263771234567", new BigDecimal("10.00")).reference();
                }));
            }
            for (Future<String> call : calls) {
                references.add(call.get());
            }
        }

        assertThat(references).hasSize(1);
        assertThat(store.stats()).isEqualTo(new PaymentStore.Stats(1, 1, 1, new BigDecimal("10.00")));
    }
}
