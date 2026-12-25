package com.payrun.api.engine;

/** Decides which threads process a batch, and nothing else. */
public interface PaymentEngine {

    String name();

    /**
     * Returns once every worker has stopped. If interrupted, it stops early with the
     * interrupt flag still set. A worker that hits an unexpected error reports it with
     * {@link PaymentBatch#fail}, so that the other workers stop too.
     */
    BatchResult process(PaymentBatch batch);
}
