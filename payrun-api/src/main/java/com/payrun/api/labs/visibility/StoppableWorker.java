package com.payrun.api.labs.visibility;

/** A worker that runs until another thread asks it to stop. */
interface StoppableWorker extends Runnable {

    /** @param self the thread that is running this worker */
    void stop(Thread self);
}
