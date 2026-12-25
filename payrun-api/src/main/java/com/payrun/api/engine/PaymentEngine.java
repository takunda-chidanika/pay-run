package com.payrun.api.engine;

/** Decides which threads process a batch, and nothing else. */
public interface PaymentEngine {

    String name();

    /**
     * Returns once every worker has stopped. If interrupted, it stops early with the
     * interrupt flag still set.
     */
    BatchResult process(PaymentBatch batch);
}
