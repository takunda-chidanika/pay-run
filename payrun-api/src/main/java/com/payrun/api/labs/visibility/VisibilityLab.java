package com.payrun.api.labs.visibility;

import com.payrun.api.labs.Lab;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Lab 2, the worker that never stops. Each broken run that works leaves one thread using a
 * whole CPU core until the app restarts. That is the bug, and nothing can stop it safely.
 */
@Component
@Profile("labs")
public class VisibilityLab implements Lab {

    // Long enough for the JIT to compile the loop. Before that, even the broken version works.
    static final Duration WARM_UP = Duration.ofSeconds(1);
    private static final Duration GIVE_UP = Duration.ofSeconds(3);

    @Override
    public String name() {
        return "visibility";
    }

    @Override
    public Map<String, Object> broken() throws InterruptedException {
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("stoppedAtOnce", run(new BrokenWorker(), Duration.ZERO));
        report.put("stoppedAfterWarmUp", run(new BrokenWorker(), WARM_UP));
        return report;
    }

    @Override
    public Map<String, Object> fixed() throws InterruptedException {
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("volatile", run(new VolatileWorker(), WARM_UP));
        report.put("interrupt", run(new InterruptibleWorker(), WARM_UP));
        return report;
    }

    /** Lets the worker run, asks it to stop, and says whether it did. */
    static String run(StoppableWorker worker, Duration warmUp) throws InterruptedException {
        // A daemon, so that a stuck worker cannot also keep the JVM alive at shutdown.
        Thread thread = Thread.ofPlatform().daemon().name("lab-" + worker.getClass().getSimpleName()).start(worker);
        Thread.sleep(warmUp);
        worker.stop(thread);
        return thread.join(GIVE_UP) ? "stopped" : "still running after " + GIVE_UP.toSeconds() + " s";
    }
}
