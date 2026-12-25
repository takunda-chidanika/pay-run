package com.payrun.api.labs.visibility;

/** Broken on purpose: another thread's write to a plain field may never be seen. */
class BrokenWorker implements StoppableWorker {

    private boolean running = true;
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
