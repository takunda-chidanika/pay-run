package com.payrun.api.engine;

import com.payrun.api.ledger.Payment;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** The baseline: one payment at a time, on the calling thread. */
@Component
public class SequentialEngine implements PaymentEngine {

    private final PaymentProcessor processor;

    public SequentialEngine(PaymentProcessor processor) {
        this.processor = processor;
    }

    @Override
    public String name() {
        return "sequential";
    }

    @Override
    public BatchResult process(PaymentBatch batch) {
        long handled = 0;
        try {
            Optional<Payment> payment;
            while ((payment = batch.next()).isPresent()) {
                processor.process(payment.get());
                handled++;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return new BatchResult(handled);
    }
}
