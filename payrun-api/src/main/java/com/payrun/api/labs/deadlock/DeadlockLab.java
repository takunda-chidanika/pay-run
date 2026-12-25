package com.payrun.api.labs.deadlock;

import com.payrun.api.labs.Lab;
import java.lang.management.ManagementFactory;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CyclicBarrier;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Lab 3, frozen transfers. One thread moves money from A to B while another moves it from
 * B to A. The broken run leaves two threads stuck until the app restarts.
 */
@Component
@Profile("labs")
public class DeadlockLab implements Lab {

    static final BigDecimal OPENING = new BigDecimal("100000.00");
    private static final int TRANSFERS = 100_000;
    private static final Duration GIVE_UP = Duration.ofSeconds(5);

    /** @param deadlocked names of the threads that the JVM itself reports as deadlocked */
    record Outcome(boolean finished, List<String> deadlocked, BigDecimal balanceA, BigDecimal balanceB, long millis) {
    }

    @Override
    public String name() {
        return "deadlock";
    }

    @Override
    public Map<String, Object> broken() throws InterruptedException {
        return Map.of("sourceFirst", run(new BrokenTransfers()));
    }

    @Override
    public Map<String, Object> fixed() throws InterruptedException {
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("ordered", run(new OrderedTransfers()));
        var tryLock = new TryLockTransfers();
        report.put("tryLock", run(tryLock));
        report.put("tryLockRetries", tryLock.retries());
        return report;
    }

    static Outcome run(Transfers transfers) throws InterruptedException {
        var a = new Account(1, OPENING);
        var b = new Account(2, OPENING);
        // Without this, one thread could finish before the other has even started.
        var together = new CyclicBarrier(2);
        long start = System.nanoTime();
        List<Thread> threads = List.of(
                start("lab-transfer-a-to-b", transfers, a, b, together),
                start("lab-transfer-b-to-a", transfers, b, a, together));

        boolean finished = true;
        for (Thread thread : threads) {
            Duration left = GIVE_UP.minusNanos(System.nanoTime() - start);
            finished &= thread.join(left.isPositive() ? left : Duration.ZERO);
        }
        long millis = Duration.ofNanos(System.nanoTime() - start).toMillis();
        // Balances are safe to read only after both joins. Otherwise a thread may still own them.
        return finished
                ? new Outcome(true, List.of(), a.balance(), b.balance(), millis)
                : new Outcome(false, deadlockedAmong(threads), null, null, millis);
    }

    private static Thread start(String name, Transfers transfers, Account from, Account to,
                                CyclicBarrier together) {
        return Thread.ofPlatform().daemon().name(name).start(() -> {
            try {
                together.await();
                for (int i = 0; i < TRANSFERS; i++) {
                    transfers.transfer(from, to, BigDecimal.ONE);
                }
            } catch (InterruptedException | BrokenBarrierException e) {
                Thread.currentThread().interrupt();
            }
        });
    }

    private static List<String> deadlockedAmong(List<Thread> threads) {
        long[] ids = ManagementFactory.getThreadMXBean().findDeadlockedThreads(); // null when there are none
        if (ids == null) {
            return List.of();
        }
        return threads.stream()
                .filter(thread -> Arrays.stream(ids).anyMatch(id -> id == thread.threadId()))
                .map(Thread::getName)
                .toList();
    }
}
