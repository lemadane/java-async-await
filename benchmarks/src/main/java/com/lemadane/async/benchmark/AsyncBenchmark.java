package com.lemadane.async.benchmark;

import org.openjdk.jmh.annotations.*;

import com.lemadane.async.await.Async;
import com.lemadane.async.await.AsyncRuntime;
import com.lemadane.async.await.AsyncScope;

import java.util.concurrent.TimeUnit;

/**
 * JMH Benchmark comparing direct virtual thread creation, static Async facade,
 * AsyncRuntime, and AsyncScope.
 */
@BenchmarkMode(Mode.Throughput)
@OutputTimeUnit(TimeUnit.SECONDS)
@State(Scope.Benchmark)
@Fork(1)
@Warmup(iterations = 2, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 3, time = 1, timeUnit = TimeUnit.SECONDS)
public class AsyncBenchmark {

    AsyncRuntime runtime;

    /**
     * Initializes the benchmark state.
     */
    @Setup
    public void setup() {
        runtime = AsyncRuntime.builder().build();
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
     * Measures async submission and awaiting using the static Async facade.
     */
    @Benchmark
    public Object staticAsyncStartAwait() {
        Async<String> task = Async.start(() -> "result");
        return task.await();
    }

    /**
     * Measures async submission and awaiting using the AsyncRuntime.
     */
    @Benchmark
    public Object runtimeAsyncAwait() {
        Async<String> task = runtime.start(() -> "result");
        return task.await();
    }

    /**
     * Measures scoped async submission and awaiting within an AutoCloseable AsyncScope.
     */
    @Benchmark
    public Object scopedAsyncAwait() {
        try (AsyncScope scope = runtime.scope()) {
            Async<String> task = scope.start(() -> "result");
            return task.await();
        }
    }
}
