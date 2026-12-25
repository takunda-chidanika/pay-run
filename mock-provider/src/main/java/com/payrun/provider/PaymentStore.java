package com.payrun.provider;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Component;

/**
 * Remembers every idempotency key. In memory only: restarting the provider forgets
 * past payments, so do not restart it between a batch and its retries.
 */
@Component
public class PaymentStore {

    public record PaidPayment(String reference, String recipient, BigDecimal amount) {
    }

    public record Stats(int keysSeen, int keysCalledMoreThanOnce, int paidCount, BigDecimal paidTotal) {
    }

    private final ConcurrentMap<String, AtomicInteger> callsPerKey = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, PaidPayment> paid = new ConcurrentHashMap<>();

    /** Records a call and returns how many calls this key has had, including this one. */
    public int recordCall(String key) {
        return callsPerKey.computeIfAbsent(key, k -> new AtomicInteger()).incrementAndGet();
    }

    /**
     * Pays once per key. computeIfAbsent is atomic per key; a separate get and put would
     * let two simultaneous calls both see "not paid yet".
     */
    public PaidPayment pay(String key, String recipient, BigDecimal amount) {
        return paid.computeIfAbsent(key,
                k -> new PaidPayment(UUID.randomUUID().toString(), recipient, amount));
    }

    /** Exact when the provider is idle, approximate while calls are in flight. */
    public Stats stats() {
        int repeated = (int) callsPerKey.values().stream().filter(calls -> calls.get() > 1).count();
        BigDecimal total = paid.values().stream().map(PaidPayment::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new Stats(callsPerKey.size(), repeated, paid.size(), total);
    }
}
