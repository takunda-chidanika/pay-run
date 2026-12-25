package com.payrun.api.engine;

import com.payrun.api.PayRunProperties;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;
import org.springframework.stereotype.Component;

/**
 * Threads by hand: start them, share the queue, join them. Everything an ExecutorService
 * would do for us (limits, results, errors, shutdown) is visible here as our own code.
 */
@Component
public class RawThreadsEngine implements PaymentEngine {

    private final PaymentProcessor processor;
    private final int workers;

    public RawThreadsEngine(PaymentProcessor processor, PayRunProperties properties) {
        this.processor = processor;
        this.workers = properties.rawThreads().workers();
    }

    @Override
    public String name() {
        return "raw-threads";
    }

    @Override
    public BatchResult process(PaymentBatch batch) {
        // Each worker writes only its own slot, so no lock is needed. We read after join(),
        // which guarantees that everything the thread wrote is visible to us.
        long[] handled = new long[workers];
        List<Thread> threads = IntStream.range(0, workers)
                .mapToObj(i -> Thread.ofPlatform().name("payrun-raw-" + i).unstarted(() -> work(batch, handled, i)))
                .toList();
        threads.forEach(Thread::start);
        joinAll(threads);
        return new BatchResult(Arrays.stream(handled).sum());
    }

    private void work(PaymentBatch batch, long[] handled, int slot) {
        try {
            handled[slot] = processor.drain(batch);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException | Error e) {
            // An exception kills only its own thread, and join() returns as if all were well.
            // Without this line a crashed worker would go unnoticed.
            batch.fail(e);
        }
    }

    /** Returns only when every worker has stopped, even if we are interrupted ourselves. */
    private static void joinAll(List<Thread> threads) {
        boolean interrupted = false;
        for (Thread thread : threads) {
            while (thread.isAlive()) {
                try {
                    thread.join();
                } catch (InterruptedException e) {
                    interrupted = true;
                    threads.forEach(Thread::interrupt);
                }
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
