package com.payrun.api.labs.race;

import java.math.BigDecimal;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

/** Lab 1 speed comparison. Every thread shares one float. Run with tools/benchmark.sh. */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.Throughput)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 2, time = 1)
@Measurement(iterations = 3, time = 1)
@Fork(2)
public class FloatBenchmark {

    @Param({"broken", "synchronized", "lock", "atomic"})
    String version;

    private FloatAccount account;

    @Setup
    public void open() {
        account = switch (version) {
            case "broken" -> new BrokenFloat(RaceLab.OPENING);
            case "synchronized" -> new SynchronizedFloat(RaceLab.OPENING);
            case "lock" -> new LockedFloat(RaceLab.OPENING);
            case "atomic" -> new AtomicFloat(RaceLab.OPENING);
            default -> throw new IllegalArgumentException(version);
        };
    }

    @Benchmark
    public void deduct() {
        account.deduct(BigDecimal.ONE);
    }
}
