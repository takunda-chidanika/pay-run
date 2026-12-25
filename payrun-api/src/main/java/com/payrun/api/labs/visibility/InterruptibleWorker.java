package com.payrun.api.labs.visibility;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;

/**
 * Fix 2: interruption. This worker waits on an empty queue, as our real workers can. A
 * volatile flag would not help it, because a blocked thread never gets back to the check.
 */
class InterruptibleWorker implements StoppableWorker {

    private final BlockingQueue<Runnable> queue = new ArrayBlockingQueue<>(1);

    @Override
    public void run() {
        try {
            while (!Thread.currentThread().isInterrupted()) {
                queue.take().run();
            }
        } catch (InterruptedException e) {
            // take() clears the flag when it throws. Set it again for whoever runs us.
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void stop(Thread self) {
        self.interrupt();
    }
}
