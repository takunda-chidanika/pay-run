package com.payrun.api.engine;

import com.payrun.api.ledger.Payment;
import java.util.Optional;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;

/**
 * A running batch: a bounded queue between one feeder thread and any number of workers.
 *
 * <p>It is a queue and not a list so that memory use does not grow with the file. When
 * workers fall behind, the queue fills and {@link #put} blocks the feeder.
 */
public class PaymentBatch {

    /** Marks the end of the queue. BlockingQueue has no "closed" state of its own. */
    private static final Object END = new Object();

    private final long id;
    private final BlockingQueue<Object> queue;

    // Written by one thread and read by others, with no lock between them.
    private volatile boolean cancelled;
    private volatile RuntimeException feedFailure;

    public PaymentBatch(long id, int queueCapacity) {
        this.id = id;
        this.queue = new ArrayBlockingQueue<>(queueCapacity);
    }

    public long id() {
        return id;
    }

    /** Waits for the next payment. Empty means the batch is finished or cancelled. */
    public Optional<Payment> next() throws InterruptedException {
        if (cancelled) {
            return Optional.empty();
        }
        Object item = queue.take();
        if (item == END) {
            // Leave the marker for the other workers. END is always last, so there is room.
            queue.put(END);
            if (feedFailure != null) {
                throw new IllegalStateException("Feeding batch " + id + " failed", feedFailure);
            }
            return Optional.empty();
        }
        // Checked again because cancel may have come while waiting. The payment stays PENDING.
        return cancelled ? Optional.empty() : Optional.of((Payment) item);
    }

    /** Called by the feeder. Blocks while the queue is full. */
    public void put(Payment payment) throws InterruptedException {
        queue.put(payment);
    }

    /** Called by the feeder, once, after its last payment. */
    public void end() throws InterruptedException {
        queue.put(END);
    }

    /** Called by the feeder instead of leaving the workers waiting for ever. */
    public void endWithFailure(RuntimeException failure) throws InterruptedException {
        feedFailure = failure;
        queue.put(END);
    }

    /** Stops handing out payments. Those already with a worker finish normally. */
    public void cancel() {
        cancelled = true;
    }

    public boolean isCancelled() {
        return cancelled;
    }
}
