package com.payrun.api.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.payrun.api.IntegrationTest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class FloatLedgerTest extends IntegrationTest {

    @Autowired
    FloatLedger ledger;

    @Test
    void threadsCannotReserveMoreThanTheFloat() throws Exception {
        long batch = newBatch();
        List<Callable<Boolean>> reservations = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            Payment payment = newPayment(batch, "2637" + (10_000_000 + i), "100.00");
            reservations.add(() -> ledger.reserve(payment));
        }

        List<Boolean> reserved = runTogether(reservations).stream().map(FloatLedgerTest::result).toList();

        assertThat(reserved).filteredOn(ok -> ok).hasSize(10); // 1000.00 / 100.00
        assertThat(balance()).isEqualByComparingTo("0.00");
        Reconciliation result = reconcile(batch);
        assertThat(result.balanced()).isTrue();
        assertThat(result.batch().get(PaymentStatus.RESERVED).count()).isEqualTo(10);
        assertThat(result.batch().get(PaymentStatus.FAILED).count()).isEqualTo(40);
    }

    @Test
    void onePaymentCanOnlyBeSettledOnce() throws Exception {
        long batch = newBatch();
        Payment payment = newPayment(batch, "263771000001", "100.00");
        ledger.reserve(payment);
        ledger.markSent(payment);

        List<Callable<Boolean>> settlements = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            boolean succeed = i % 2 == 0;
            settlements.add(() -> {
                if (succeed) {
                    ledger.settleSucceeded(payment);
                } else {
                    ledger.settleFailed(payment, "Declined");
                }
                return true;
            });
        }

        List<Future<Boolean>> results = runTogether(settlements);

        assertThat(results).filteredOn(f -> f.state() == Future.State.SUCCESS).hasSize(1);
        assertThat(reconcile(batch).balanced()).isTrue();
    }

    @Test
    void reconciliationNoticesMissingMoney() {
        long batch = newBatch();
        ledger.reserve(newPayment(batch, "263771000001", "100.00"));
        assertThat(reconcile(batch).balanced()).isTrue();

        jdbc.update("UPDATE account SET balance = balance - 0.01 WHERE id = 1");

        assertThat(reconcile(batch).balanced()).isFalse();
    }

    @Test
    void aPaymentCannotBeReservedTwice() {
        Payment payment = newPayment(newBatch(), "263771000001", "100.00");
        ledger.reserve(payment);
        assertThatThrownBy(() -> ledger.reserve(payment)).isInstanceOf(IllegalStateException.class);
        assertThat(balance()).isEqualByComparingTo("900.00");
    }

    /** Starts every task at the same moment and waits for all of them. */
    private static <T> List<Future<T>> runTogether(List<Callable<T>> tasks) throws InterruptedException {
        var barrier = new CyclicBarrier(tasks.size());
        List<Callable<T>> together = tasks.stream().<Callable<T>>map(task -> () -> {
            barrier.await();
            return task.call();
        }).toList();
        try (var pool = Executors.newFixedThreadPool(
                tasks.size(), Thread.ofPlatform().name("test-worker-", 0).factory())) {
            return pool.invokeAll(together);
        }
    }

    private static <T> T result(Future<T> future) {
        try {
            return future.get();
        } catch (InterruptedException | ExecutionException e) {
            throw new AssertionError(e);
        }
    }
}
