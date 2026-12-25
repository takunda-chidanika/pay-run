package com.payrun.api.engine;

import com.payrun.api.PayRunProperties;
import com.payrun.api.check.CheckResult;
import com.payrun.api.check.PaymentChecks;
import com.payrun.api.ledger.FloatLedger;
import com.payrun.api.ledger.Payment;
import com.payrun.api.provider.ProviderClient;
import com.payrun.api.provider.ProviderResult;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * The full path of one payment, shared by every engine. It has no mutable state, so any
 * number of threads can use it at once. It has no @Transactional on purpose: each ledger
 * call commits by itself, and nothing is open during the provider call.
 */
@Component
public class PaymentProcessor {

    private final PaymentChecks checks;
    private final FloatLedger ledger;
    private final ProviderClient provider;
    private final PayRunProperties.Provider config;

    public PaymentProcessor(PaymentChecks checks, FloatLedger ledger, ProviderClient provider,
                            PayRunProperties properties) {
        this.checks = checks;
        this.ledger = ledger;
        this.provider = provider;
        this.config = properties.provider();
    }

    /**
     * One worker's whole job: process payments until the batch has no more to give.
     *
     * @return how many payments this worker handled
     */
    public long drain(PaymentBatch batch) throws InterruptedException {
        long handled = 0;
        Optional<Payment> payment;
        while ((payment = batch.next()).isPresent()) {
            process(payment.get());
            handled++;
        }
        return handled;
    }

    /**
     * @throws InterruptedException if interrupted while waiting for a permit or a retry. The
     *                              payment keeps its last saved status and its reserved money.
     */
    public void process(Payment payment) throws InterruptedException {
        CheckResult check = checks.check(payment);
        if (!check.passed()) {
            ledger.reject(payment, check.reason());
            return;
        }
        if (ledger.reserve(payment)) {
            sendUntilSettled(payment);
        }
    }

    private void sendUntilSettled(Payment payment) throws InterruptedException {
        // Once any attempt is ambiguous, a later "busy" cannot prove the payment failed.
        boolean mayHavePaid = false;

        for (int attempt = 1; attempt <= config.maxAttempts(); attempt++) {
            if (attempt > 1) {
                Thread.sleep(config.retryDelay());
            }
            ProviderResult result;
            // Held only for the call, never while waiting to retry.
            try (var _ = provider.acquirePermit()) {
                ledger.markSent(payment);
                result = provider.send(payment);
            }
            switch (result) {
                case ProviderResult.Paid _ -> {
                    ledger.settleSucceeded(payment);
                    return;
                }
                case ProviderResult.Declined(String reason) -> {
                    ledger.settleFailed(payment, reason);
                    return;
                }
                case ProviderResult.Unknown(String reason) -> {
                    mayHavePaid = true;
                    ledger.markUnknown(payment, reason);
                }
                case ProviderResult.Busy _ -> {
                    if (mayHavePaid) {
                        ledger.markUnknown(payment, "Provider busy after an unanswered attempt");
                    } else if (attempt == config.maxAttempts()) {
                        ledger.settleFailed(payment, "Provider busy");
                    }
                }
            }
        }
    }
}
