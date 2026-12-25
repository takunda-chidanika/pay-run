package com.payrun.api.labs.visibility;

/**
 * Fix 1: volatile. A write happens-before every later read of the same field, so the
 * compiler must really read it on each pass. Enough for a worker that never blocks.
 */
class VolatileWorker implements StoppableWorker {

    private volatile boolean running = true;
    private long iterations;

    @Override
    public void run() {
        while (running) {
            iterations++;
        }
    }

    @Override
    public void stop(Thread self) {
        running = false;
    }
}
