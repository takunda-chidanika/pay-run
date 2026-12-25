package com.payrun.api.feeder;

import com.payrun.api.PayRunProperties;
import com.payrun.api.batch.BatchRepository;
import com.payrun.api.batch.BatchStatus;
import com.payrun.api.engine.BatchResult;
import com.payrun.api.engine.PaymentBatch;
import com.payrun.api.engine.PaymentEngine;
import jakarta.annotation.PreDestroy;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Runs one batch at a time, so that two batches never distort each other's timing. */
@Component
public class BatchRunner {

    private static final Logger log = LoggerFactory.getLogger(BatchRunner.class);

    private final BatchFeeder feeder;
    private final BatchRepository batches;
    private final Map<String, PaymentEngine> engines;
    private final int queueCapacity;
    private final Map<Long, PaymentBatch> active = new ConcurrentHashMap<>();
    private final ExecutorService executor =
            Executors.newSingleThreadExecutor(Thread.ofPlatform().name("payrun-batch-runner").factory());

    public BatchRunner(BatchFeeder feeder, BatchRepository batches, List<PaymentEngine> engines,
                       PayRunProperties properties) {
        this.feeder = feeder;
        this.batches = batches;
        this.engines = engines.stream().collect(Collectors.toMap(PaymentEngine::name, Function.identity()));
        this.queueCapacity = properties.queueCapacity();
    }

    public boolean hasEngine(String name) {
        return engines.containsKey(name);
    }

    /** Call only after the batch and its rows are committed: the feeder uses another connection. */
    public void submit(long batchId, String engineName) {
        PaymentEngine engine = engines.get(engineName);
        PaymentBatch batch = new PaymentBatch(batchId, queueCapacity);
        active.put(batchId, batch);
        executor.execute(() -> run(batch, engine));
    }

    /** Returns false if the batch is not queued or running. */
    public boolean cancel(long batchId) {
        PaymentBatch batch = active.get(batchId);
        if (batch == null) {
            return false;
        }
        batch.cancel();
        return true;
    }

    private void run(PaymentBatch batch, PaymentEngine engine) {
        try {
            if (batch.isCancelled()) {
                batches.finish(batch.id(), BatchStatus.CANCELLED);
                return;
            }
            batches.start(batch.id());
            BatchResult result = runEngine(batch, engine);
            if (Thread.currentThread().isInterrupted()) {
                // Shutting down. The batch stays RUNNING, because it is unfinished, not failed.
                log.warn("Batch {} stopped by shutdown after {} payments", batch.id(), result.handled());
                return;
            }
            if (batch.failure() != null) {
                throw new IllegalStateException("A worker or the feeder failed", batch.failure());
            }
            batches.finish(batch.id(), batch.isCancelled() ? BatchStatus.CANCELLED : BatchStatus.COMPLETED);
            log.info("Batch {} finished on {}: {} payments handled", batch.id(), engine.name(), result.handled());
        } catch (RuntimeException e) {
            log.error("Batch {} failed on {}", batch.id(), engine.name(), e);
            batches.finish(batch.id(), BatchStatus.FAILED);
        } finally {
            active.remove(batch.id());
        }
    }

    private BatchResult runEngine(PaymentBatch batch, PaymentEngine engine) {
        Future<?> feeding = feeder.start(batch);
        try {
            return engine.process(batch);
        } finally {
            // If the engine stopped early, the feeder may be blocked on a full queue that
            // nobody will empty. Interrupting it is the only way to free its thread.
            feeding.cancel(true);
        }
    }

    @PreDestroy
    void shutdown() throws InterruptedException {
        executor.shutdownNow();
        // Give the payment in flight time to record its outcome before the connection pool closes.
        if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
            log.warn("Batch runner did not stop in time");
        }
    }
}
