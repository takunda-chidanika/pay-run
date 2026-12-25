package com.payrun.api.engine;

import com.payrun.api.PayRunProperties;
import com.payrun.api.check.CheckResult;
import com.payrun.api.check.PaymentChecks;
import com.payrun.api.ledger.FloatLedger;
import com.payrun.api.ledger.Payment;
import com.payrun.api.provider.ProviderClient;
import com.payrun.api.provider.ProviderResult;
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
     * @throws InterruptedException if interrupted between attempts. The payment stays SENT or
     *                              UNKNOWN with its money reserved, which is true and recoverable.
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
            ledger.markSent(payment);
            switch (provider.send(payment)) {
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
