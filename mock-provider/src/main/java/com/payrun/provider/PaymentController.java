package com.payrun.provider;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Objects;
import java.util.SplittableRandom;
import java.util.concurrent.Semaphore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PaymentController {

    private static final Logger log = LoggerFactory.getLogger(PaymentController.class);

    public record PaymentRequest(String recipient, BigDecimal amount) {
    }

    enum Outcome { PAY, DECLINE, PAY_THEN_HANG, HANG_WITHOUT_PAYING }

    private final ProviderProperties properties;
    private final PaymentStore store;
    private final Semaphore slots;

    public PaymentController(ProviderProperties properties, PaymentStore store) {
        this.properties = properties;
        this.store = store;
        this.slots = new Semaphore(properties.maxConcurrent());
    }

    @PostMapping("/payments")
    public ResponseEntity<?> pay(@RequestHeader("Idempotency-Key") String key,
                                 @RequestBody PaymentRequest request) throws InterruptedException {
        // tryAcquire, not acquire: an overloaded provider refuses, it does not queue.
        if (!slots.tryAcquire()) {
            log.info("key={} refused: busy", key);
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).build();
        }
        try {
            return handle(key, request);
        } finally {
            slots.release();
        }
    }

    private ResponseEntity<?> handle(String key, PaymentRequest request) throws InterruptedException {
        int call = store.recordCall(key);
        Outcome outcome = outcomeFor(request);
        log.info("key={} call={} outcome={}", key, call, outcome);

        // Only the first call hangs, so a retry with the same key can find the truth.
        if (call == 1 && outcome == Outcome.PAY_THEN_HANG) {
            store.pay(key, request.recipient(), request.amount());
            Thread.sleep(properties.timeoutDelay());
            return ResponseEntity.status(HttpStatus.GATEWAY_TIMEOUT).build();
        }
        if (call == 1 && outcome == Outcome.HANG_WITHOUT_PAYING) {
            Thread.sleep(properties.timeoutDelay());
            return ResponseEntity.status(HttpStatus.GATEWAY_TIMEOUT).build();
        }

        sleep(properties.latency());
        if (outcome == Outcome.DECLINE) {
            return ResponseEntity.unprocessableContent().build();
        }
        return ResponseEntity.ok(store.pay(key, request.recipient(), request.amount()));
    }

    /**
     * Depends on the payment, not on call order or the random key, so every engine
     * meets the same failures when it runs the same file.
     */
    Outcome outcomeFor(PaymentRequest request) {
        long hash = Objects.hash(request.recipient(), request.amount().stripTrailingZeros());
        double roll = new SplittableRandom(properties.seed() * 31 + hash).nextDouble();
        if (roll < properties.failureRate()) {
            return Outcome.DECLINE;
        }
        double intoTimeouts = roll - properties.failureRate();
        if (intoTimeouts < properties.timeoutRate()) {
            return intoTimeouts < properties.timeoutRate() / 2 ? Outcome.PAY_THEN_HANG : Outcome.HANG_WITHOUT_PAYING;
        }
        return Outcome.PAY;
    }

    @GetMapping("/stats")
    public PaymentStore.Stats stats() {
        return store.stats();
    }

    private static void sleep(Duration duration) throws InterruptedException {
        if (duration.isPositive()) {
            Thread.sleep(duration);
        }
    }
}
