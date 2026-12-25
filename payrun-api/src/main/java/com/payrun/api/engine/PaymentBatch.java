package com.payrun.api.engine;

import com.payrun.api.ledger.Payment;
import java.util.Optional;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.atomic.AtomicReference;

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
    private final AtomicReference<Throwable> failure = new AtomicReference<>();

    public PaymentBatch(long id, int queueCapacity) {
        this.id = id;
        this.queue = new ArrayBlockingQueue<>(queueCapacity);
    }

    public long id() {
        return id;
    }

    /** Waits for the next payment. Empty means there is no more work: finished, cancelled or failed. */
    public Optional<Payment> next() throws InterruptedException {
        if (isStopped()) {
            return Optional.empty();
        }
        Object item = queue.take();
        if (item == END) {
            // Leave the marker for the other workers. END is always last, so there is room.
            queue.put(END);
            return Optional.empty();
        }
        // Checked again because the batch may have stopped while we waited. The payment stays PENDING.
        return isStopped() ? Optional.empty() : Optional.of((Payment) item);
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
    public void endWithFailure(RuntimeException cause) throws InterruptedException {
        fail(cause);
        queue.put(END);
    }

    /** Stops handing out payments. Those already with a worker finish normally. */
    public void cancel() {
        cancelled = true;
    }

    /**
     * Stops the batch because something unexpected broke. Several workers often hit the
     * same broken database at once, so only the first cause is kept.
     */
    public void fail(Throwable cause) {
        failure.compareAndSet(null, cause);
    }

    /** The first failure, or null. */
    public Throwable failure() {
        return failure.get();
    }

    public boolean isStopped() {
        return cancelled || failure.get() != null;
    }

    public boolean isCancelled() {
        return cancelled;
    }
}
