package com.lemadane.async.await;

import org.junit.jupiter.api.Test;

import com.lemadane.async.await.Async;
import com.lemadane.async.await.AsyncDecorator;
import com.lemadane.async.await.AsyncExecutionException;
import com.lemadane.async.await.AsyncInterruptedException;
import com.lemadane.async.await.AsyncRuntime;
import com.lemadane.async.await.AsyncScope;
import com.lemadane.async.await.AsyncTimeoutException;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class ComprehensiveTest {

    @Test
    void testSuccessfulResult() {
        Async<String> task = Async.start(() -> "success");
        assertEquals("success", task.await());
    }

    @Test
    void testNullResult() {
        Async<Void> task = Async.start(() -> null);
        assertNull(task.await());
    }

    @Test
    void testRuntimeException() {
        Async<String> task = Async.start(() -> {
            throw new IllegalArgumentException("runtime exception");
        });
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> task.await());
        assertEquals("runtime exception", ex.getMessage());
    }

    @Test
    void testCheckedException() {
        Async<String> task = Async.start(() -> {
            throw new IOException("checked exception");
        });
        AsyncExecutionException ex = assertThrows(AsyncExecutionException.class, () -> task.await());
        assertInstanceOf(IOException.class, ex.getCause());
        assertEquals("checked exception", ex.getCause().getMessage());
    }

    @Test
    void testErrorRethrown() {
        Async<String> task = Async.start(() -> {
            throw new StackOverflowError("error");
        });
        StackOverflowError err = assertThrows(StackOverflowError.class, () -> task.await());
        assertEquals("error", err.getMessage());
    }

    @Test
    void testCancellationBeforeStart() throws Exception {
        AsyncRuntime runtime = AsyncRuntime.builder().build();
        Async<String> task = runtime.createUnstartedTask("unstarted", () -> "ok");
        assertTrue(task.cancel(true));
        assertTrue(task.isCancelled());
        assertTrue(task.isDone());
        assertEquals(Async.State.CANCELLED, task.lifecycleState());

        task.start(); // Should do nothing
        assertThrows(CancellationException.class, task::await);
        runtime.close();
    }

    @Test
    void testCancellationWhileRunning() throws Exception {
        CountDownLatch running = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Async<String> task = Async.start(() -> {
            running.countDown();
            release.await();
            return "never";
        });
        assertTrue(running.await(2, TimeUnit.SECONDS));
        assertTrue(task.cancel(true));
        assertTrue(task.isCancelled());
        assertTrue(task.isDone());
        assertEquals(Async.State.CANCELLED, task.lifecycleState());
        assertThrows(CancellationException.class, task::await);
        release.countDown();
    }

    @Test
    void testCancellationAfterCompletion() {
        Async<String> task = Async.start(() -> "completed");
        assertEquals("completed", task.await());
        assertFalse(task.cancel(true));
        assertFalse(task.isCancelled());
        assertTrue(task.isDone());
    }

    @Test
    void testMultipleCancellationAttempts() throws Exception {
        CountDownLatch running = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Async<String> task = Async.start(() -> {
            running.countDown();
            release.await();
            return "never";
        });
        assertTrue(running.await(2, TimeUnit.SECONDS));
        assertTrue(task.cancel(true));
        assertFalse(task.cancel(true)); // Second attempt returns false
        release.countDown();
    }

    @Test
    void testMultipleAwaits() {
        Async<String> task = Async.start(() -> "val");
        assertEquals("val", task.await());
        assertEquals("val", task.await());
    }

    @Test
    void testConcurrentAwaits() throws Exception {
        CountDownLatch running = new CountDownLatch(1);
        CountDownLatch startAwait = new CountDownLatch(1);
        Async<String> task = Async.start(() -> {
            running.countDown();
            Thread.sleep(100);
            return "val";
        });
        assertTrue(running.await(2, TimeUnit.SECONDS));

        AtomicReference<String> result1 = new AtomicReference<>();
        AtomicReference<String> result2 = new AtomicReference<>();

        Thread t1 = Thread.ofVirtual().start(() -> {
            startAwait.countDown();
            result1.set(task.await());
        });

        Thread t2 = Thread.ofVirtual().start(() -> {
            result2.set(task.await());
        });

        t1.join();
        t2.join();

        assertEquals("val", result1.get());
        assertEquals("val", result2.get());
    }

    @Test
    void testAwaitAfterCancellation() {
        Async<String> task = Async.start(() -> {
            Thread.sleep(5000);
            return "never";
        });
        task.cancel(true);
        assertThrows(CancellationException.class, task::await);
    }

    @Test
    void testAwaitAfterFailure() {
        Async<String> task = Async.start(() -> {
            throw new RuntimeException("failed");
        });
        RuntimeException ex = assertThrows(RuntimeException.class, () -> task.await());
        assertEquals("failed", ex.getMessage());
        RuntimeException ex2 = assertThrows(RuntimeException.class, () -> task.await());
        assertEquals("failed", ex2.getMessage());
    }

    @Test
    void testAwaitAfterSuccess() {
        Async<String> task = Async.start(() -> "success");
        assertEquals("success", task.await());
        assertEquals("success", task.await());
    }

    @Test
    void testRuntimeShutdownAndSubmissionAfterShutdown() {
        AsyncRuntime runtime = AsyncRuntime.builder().build();
        runtime.close();
        assertTrue(runtime.isShutdown());

        assertThrows(IllegalStateException.class, () -> runtime.start(() -> "fail"));
    }

    @Test
    void testCloseEmptyScope() {
        try (AsyncScope scope = Async.scope()) {
            assertFalse(scope.isClosed());
        }
    }

    @Test
    void testCloseScopeWithCompletedTasks() {
        try (AsyncScope scope = Async.scope()) {
            Async<String> task = scope.start(() -> "done");
            assertEquals("done", task.await());
        }
    }

    @Test
    void testCloseScopeWithRunningTasks() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch interruptedLatch = new CountDownLatch(1);
        AtomicBoolean interrupted = new AtomicBoolean(false);
        Async<Void> child;
        try (AsyncScope scope = Async.scope()) {
            child = scope.start(() -> {
                started.countDown();
                try {
                    Thread.sleep(5000);
                } catch (InterruptedException e) {
                    interrupted.set(true);
                    interruptedLatch.countDown();
                }
            });
            assertTrue(started.await(2, TimeUnit.SECONDS));
        }
        assertTrue(child.isCancelled());
        assertTrue(interruptedLatch.await(2, TimeUnit.SECONDS));
        assertTrue(interrupted.get());
    }

    @Test
    void testCloseScopeMultipleTimesIdempotent() {
        AsyncScope scope = Async.scope();
        scope.close();
        assertTrue(scope.isClosed());
        scope.close(); // safe and idempotent
    }

    @Test
    void testSubmitAfterCloseFails() {
        AsyncScope scope = Async.scope();
        scope.close();
        assertThrows(IllegalStateException.class, () -> scope.start(() -> "fail"));
    }

    @Test
    void testNestedScopesBehaveIndependently() {
        try (AsyncScope parent = Async.scope()) {
            Async<String> parentTask = parent.start(() -> "parent");
            try (AsyncScope child = Async.scope()) {
                Async<String> childTask = child.start(() -> "child");
                assertEquals("child", childTask.await());
            }
            assertEquals("parent", parentTask.await());
        }
    }

    @Test
    void testScopeDeadlockFreeWhenClosedFromInsideChildTask() throws Exception {
        CountDownLatch closeDone = new CountDownLatch(1);
        AsyncScope scope = Async.scope();
        try {
            scope.start(() -> {
                scope.close();
                closeDone.countDown();
            });
            assertTrue(closeDone.await(5, TimeUnit.SECONDS));
        } finally {
            scope.close();
        }
    }

    @Test
    void testAwaitTimeoutWithoutCancellation() throws Exception {
        CountDownLatch running = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Async<String> task = Async.start("slow", () -> {
            running.countDown();
            release.await();
            return "done";
        });
        assertTrue(running.await(2, TimeUnit.SECONDS));

        assertThrows(AsyncTimeoutException.class, () -> task.await(Duration.ofMillis(50)));
        assertTrue(task.isRunning()); // Async is still running!

        release.countDown();
        assertEquals("done", task.await());
    }

    @Test
    void testAwaitTimeoutWithCancellation() throws Exception {
        CountDownLatch running = new CountDownLatch(1);
        Async<String> task = Async.start("slow", () -> {
            running.countDown();
            Thread.sleep(5000);
            return "done";
        });
        assertTrue(running.await(2, TimeUnit.SECONDS));

        assertThrows(AsyncTimeoutException.class, () -> task.awaitAndCancel(Duration.ofMillis(50)));
        assertTrue(task.isCancelled()); // Async was cancelled!
    }

    @Test
    void testInvalidTimeoutDurations() {
        Async<String> task = Async.start(() -> "val");
        assertThrows(IllegalArgumentException.class, () -> task.await(Duration.ofMillis(-5)));
    }

    @Test
    void testAwaitingThreadInterrupted() throws Exception {
        CountDownLatch running = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Async<String> task = Async.start(() -> {
            running.countDown();
            release.await();
            return "done";
        });
        assertTrue(running.await(2, TimeUnit.SECONDS));

        CountDownLatch interruptedThrown = new CountDownLatch(1);
        Thread awaiter = Thread.ofVirtual().start(() -> {
            try {
                task.await();
            } catch (AsyncInterruptedException e) {
                interruptedThrown.countDown();
            }
        });

        awaiter.interrupt();
        assertTrue(interruptedThrown.await(2, TimeUnit.SECONDS));
        release.countDown();
    }

    @Test
    void testChildTaskThrowsInterruptedExceptionDoesNotInterruptAwaitingThread() {
        Async<String> task = Async.start(() -> {
            throw new InterruptedException("child interrupted");
        });

        AsyncExecutionException ex = assertThrows(AsyncExecutionException.class, () -> task.await());
        assertInstanceOf(InterruptedException.class, ex.getCause());
        assertFalse(Thread.currentThread().isInterrupted()); // Awaiting thread is NOT interrupted!
    }

    @Test
    void testDecoratorCompositionAndOrder() {
        AtomicReference<String> order = new AtomicReference<>("");
        AsyncDecorator d1 = op -> () -> {
            order.accumulateAndGet("1", (o, n) -> o + n);
            op.run();
        };
        AsyncDecorator d2 = op -> () -> {
            order.accumulateAndGet("2", (o, n) -> o + n);
            op.run();
        };

        AsyncRuntime runtime = AsyncRuntime.builder()
                .taskDecorator(d1.andThen(d2))
                .build();

        Async<Void> task = runtime.start(() -> {});
        task.await();
        assertEquals("12", order.get());
        runtime.close();
    }

    @Test
    void testDecoratorFailurePreservesException() {
        AsyncDecorator failingDecorator = op -> {
            throw new RuntimeException("decorator setup failed");
        };

        AsyncRuntime runtime = AsyncRuntime.builder()
                .taskDecorator(failingDecorator)
                .build();

        // Throws immediately during submission
        assertThrows(RuntimeException.class, () -> runtime.start(() -> "val"));
        runtime.close();
    }

    @Test
    void testResourceOwnershipOwnedExecutorServiceClosed() {
        var executor = Executors.newVirtualThreadPerTaskExecutor();
        AsyncRuntime runtime = AsyncRuntime.builder()
                .executorService(executor, true)
                .build();

        runtime.close();
        assertTrue(executor.isShutdown());
    }

    @Test
    void testResourceOwnershipCallerOwnedExecutorServiceNotClosed() {
        var executor = Executors.newVirtualThreadPerTaskExecutor();
        AsyncRuntime runtime = AsyncRuntime.builder()
                .executorService(executor, false)
                .build();

        runtime.close();
        assertFalse(executor.isShutdown());
        executor.close();
    }
}
