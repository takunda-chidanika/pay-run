package com.payrun.api.check;

import com.payrun.api.PayRunProperties;
import com.payrun.api.ledger.FloatLedger;
import com.payrun.api.ledger.Payment;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** Recipient, limit and duplicate checks, one after another. Lab 6 runs them in parallel. */
@Component
public class PaymentChecks {

    private static final Pattern MOBILE_NUMBER = Pattern.compile("2637\\d{8}");

    private final PayRunProperties properties;
    private final FloatLedger ledger;

    public PaymentChecks(PayRunProperties properties, FloatLedger ledger) {
        this.properties = properties;
        this.ledger = ledger;
    }

    public CheckResult check(Payment payment) {
        if (!MOBILE_NUMBER.matcher(payment.recipient()).matches()) {
            return CheckResult.rejected("Invalid recipient");
        }
        if (payment.amount().compareTo(properties.maxPaymentAmount()) > 0) {
            return CheckResult.rejected("Amount over limit");
        }
        if (ledger.hasEarlierDuplicate(payment)) {
            return CheckResult.rejected("Duplicate of an earlier row");
        }
        return CheckResult.PASSED;
    }
}
