package com.payrun.api.labs.race;

import com.payrun.api.labs.Lab;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Lab 1, vanishing money: 100 threads each take $1 from $100,000, 1,000 times. */
@Component
@Profile("labs")
public class RaceLab implements Lab {

    static final BigDecimal OPENING = new BigDecimal("100000.00");
    private static final int THREADS = 100;
    private static final int DEDUCTIONS = 1_000;

    @Override
    public String name() {
        return "race";
    }

    @Override
    public Map<String, Object> broken() throws InterruptedException {
        Map<String, Object> report = report();
        report.put("actualBalance", run(new BrokenFloat(OPENING)));
        return report;
    }

    @Override
    public Map<String, Object> fixed() throws InterruptedException {
        Map<String, Object> report = report();
        report.put("synchronized", run(new SynchronizedFloat(OPENING)));
        report.put("reentrantLock", run(new LockedFloat(OPENING)));
        report.put("atomicLong", run(new AtomicFloat(OPENING)));
        return report;
    }

    /** Returns the balance after every thread has finished. */
    static BigDecimal run(FloatAccount account) throws InterruptedException {
        var start = new CountDownLatch(1);
        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            threads.add(Thread.ofPlatform().name("lab-race-" + i).start(() -> {
                try {
                    start.await();
                } catch (InterruptedException e) {
                    return;
                }
                for (int n = 0; n < DEDUCTIONS; n++) {
                    account.deduct(BigDecimal.ONE);
                }
            }));
        }
        // Released together. Otherwise the first threads could finish before the last ones start.
        start.countDown();
        for (Thread thread : threads) {
            thread.join();
        }
        return account.balance();
    }

    private static Map<String, Object> report() {
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("openingBalance", OPENING);
        report.put("deductions", THREADS * DEDUCTIONS);
        report.put("expectedBalance", new BigDecimal("0.00"));
        return report;
    }
}
