package com.lemadane.concur.benchmark;

import org.openjdk.jmh.annotations.*;

import com.lemadane.concur.Concur;
import com.lemadane.concur.ConcurRuntime;
import com.lemadane.concur.ConcurScope;

import java.util.concurrent.TimeUnit;

/**
 * JMH Benchmark comparing direct virtual thread creation, static Concur facade,
 * ConcurRuntime, and ConcurScope.
 */
@BenchmarkMode(Mode.Throughput)
@OutputTimeUnit(TimeUnit.SECONDS)
@State(Scope.Benchmark)
@Fork(1)
@Warmup(iterations = 2, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 3, time = 1, timeUnit = TimeUnit.SECONDS)
public class ConcurBenchmark {

    ConcurRuntime runtime;

    /**
     * Initializes the benchmark state.
     */
    @Setup
    public void setup() {
        runtime = ConcurRuntime.builder().build();
    }

    /**
     * Tears down the benchmark state.
     */
    @TearDown
    public void tearDown() {
        runtime.close();
    }

    /**
     * Measures raw virtual thread creation and joining overhead.
     */
    @Benchmark
    public void directVirtualThread() throws InterruptedException {
        Thread thread = Thread.ofVirtual().start(() -> {});
        thread.join();
    }

    /**
     * Measures task submission and awaiting using the static Concur facade.
     */
    @Benchmark
    public Object staticConcurStartAwait() {
        Concur<String> task = Concur.start(() -> "result");
        return task.await();
    }

    /**
     * Measures task submission and awaiting using the ConcurRuntime.
     */
    @Benchmark
    public Object runtimeConcurAwait() {
        Concur<String> task = runtime.start(() -> "result");
        return task.await();
    }

    /**
     * Measures scoped task submission and awaiting within an AutoCloseable ConcurScope.
     */
    @Benchmark
    public Object scopedConcurAwait() {
        try (ConcurScope scope = runtime.scope()) {
            Concur<String> task = scope.start(() -> "result");
            return task.await();
        }
    }
}
