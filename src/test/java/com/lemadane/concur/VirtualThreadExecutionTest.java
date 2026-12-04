package com.lemadane.concur;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import com.lemadane.concur.Concur;
import com.lemadane.concur.ConcurRuntime;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(10)
class VirtualThreadExecutionTest {
    @Test
    void defaultAndCustomRuntimesRunTaskBodiesOnVirtualThreads() {
        assertTrue(Concur.start(() -> Thread.currentThread().isVirtual()).await());
        try (var platformExecutor = Executors.newSingleThreadExecutor();
             var virtualExecutor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (var executor : java.util.List.of(platformExecutor, virtualExecutor)) {
                AtomicBoolean decoratedOnVirtualThread = new AtomicBoolean();
                try (var runtime = ConcurRuntime.builder().executorService(executor, false)
                        .taskDecorator(task -> () -> {
                            decoratedOnVirtualThread.set(Thread.currentThread().isVirtual());
                            task.run();
                        }).build()) {
                    var task = runtime.start(() -> Thread.currentThread().isVirtual());
                    assertTrue(task.await());
                    assertTrue(task.isVirtualThread());
                    assertTrue(decoratedOnVirtualThread.get());
                    var deferred = runtime.createUnstartedTask("deferred",
                            () -> Thread.currentThread().isVirtual());
                    deferred.start();
                    assertTrue(deferred.await());
                    runtime.scoped(scope -> {
                        assertTrue(scope.start(() -> Thread.currentThread().isVirtual()).await());
                        return null;
                    });
                    AtomicBoolean runnableVirtual = new AtomicBoolean();
                    runtime.start((Runnable) () -> runnableVirtual.set(Thread.currentThread().isVirtual())).await();
                    assertTrue(runnableVirtual.get());
                }
            }
        }
    }

    @Test
    void platformExecutorKeepsTasksQueuedAndCancellationInterruptsVirtualThread() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch interrupted = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicBoolean secondStarted = new AtomicBoolean();
        try (var executor = Executors.newSingleThreadExecutor();
             var runtime = ConcurRuntime.builder().executorService(executor, false).build()) {
            var first = runtime.start(() -> {
                assertTrue(Thread.currentThread().isVirtual());
                started.countDown();
                try {
                    release.await();
                } catch (InterruptedException e) {
                    interrupted.countDown();
                    release.await();
                }
                return null;
            });
            try {
                assertTrue(started.await(2, TimeUnit.SECONDS));
                var second = runtime.start(() -> secondStarted.set(true));
                first.cancel(true);
                assertTrue(interrupted.await(2, TimeUnit.SECONDS));
                assertFalse(secondStarted.get());
                release.countDown();
                second.await();
                assertTrue(second.isVirtualThread());
            } finally {
                release.countDown();
            }
        }
    }

    @Test
    void executorShutdownInterruptsTheVirtualTask() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch interrupted = new CountDownLatch(1);
        try (var executor = Executors.newSingleThreadExecutor();
             var runtime = ConcurRuntime.builder().executorService(executor, false).build()) {
            var task = runtime.start(() -> {
                started.countDown();
                try {
                    new CountDownLatch(1).await();
                } catch (InterruptedException e) {
                    interrupted.countDown();
                }
            });
            assertTrue(started.await(2, TimeUnit.SECONDS));
            executor.shutdownNow();
            assertTrue(interrupted.await(2, TimeUnit.SECONDS));
            assertTrue(task.isCancelled());
        }
    }
}
