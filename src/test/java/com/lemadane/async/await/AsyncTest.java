package com.lemadane.async.await;

import org.junit.jupiter.api.Test;

import com.lemadane.async.await.Async;
import com.lemadane.async.await.AsyncDecorator;
import com.lemadane.async.await.AsyncExecutionException;
import com.lemadane.async.await.AsyncRuntime;
import com.lemadane.async.await.AsyncScope;
import com.lemadane.async.await.AsyncTimeoutException;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static com.lemadane.async.await.Async.start;
import static org.junit.jupiter.api.Assertions.*;

class AsyncTest {

    @Test
    void runsCallableOnVirtualThread() {
        Async<Boolean> task = start(() -> Thread.currentThread().isVirtual());
        assertTrue(task.await());
        assertTrue(task.isVirtualThread());
    }

    @Test
    void runsRunnableReturningVoidTask() {
        AtomicBoolean ran = new AtomicBoolean(false);
        Async<Void> task = start(() -> ran.set(true));
        task.await();
        assertTrue(ran.get());
    }

    @Test
    void namesTaskAndThread() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<String> threadName = new AtomicReference<>();
        Async<String> task = start("test-operation", () -> {
            threadName.set(Thread.currentThread().getName());
            latch.countDown();
            return "ok";
        });
        assertTrue(latch.await(2, TimeUnit.SECONDS));
        assertEquals("test-operation", task.name());
        assertTrue(threadName.get().contains("test-operation"), "Thread name should contain task name: " + threadName.get());
        assertEquals("ok", task.await());
    }

    @Test
    void tasksOverlapConcurrently() throws Exception {
        CountDownLatch bothStarted = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);

        Async<String> task1 = start(() -> {
            bothStarted.countDown();
            release.await();
            return "one";
        });

        Async<String> task2 = start(() -> {
            bothStarted.countDown();
            release.await();
            return "two";
        });

        assertTrue(bothStarted.await(2, TimeUnit.SECONDS));
        release.countDown();

        assertEquals("one", task1.await());
        assertEquals("two", task2.await());
    }

    @Test
    void rethrowsRuntimeExceptionDirectly() {
        Async<String> task = start(() -> {
            throw new IllegalStateException("Simulated failure");
        });

        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> task.await());
        assertEquals("Simulated failure", ex.getMessage());
    }

    @Test
    void rethrowsErrorDirectly() {
        Async<String> task = start(() -> {
            throw new OutOfMemoryError("Simulated OOM");
        });

        Error error = assertThrows(OutOfMemoryError.class, () -> task.await());
        assertEquals("Simulated OOM", error.getMessage());
    }

    @Test
    void wrapsCheckedExceptionInAsyncTaskExecutionException() {
        Async<String> task = start(() -> {
            throw new IOException("IO error");
        });

        AsyncExecutionException ex = assertThrows(AsyncExecutionException.class, () -> task.await());
        assertInstanceOf(IOException.class, ex.getCause());
        assertEquals("IO error", ex.getCause().getMessage());
    }

    @Test
    void handlesAwaitTimeout() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        Async<String> task = start("slow-task", () -> {
            latch.await();
            return "done";
        });

        AsyncTimeoutException timeoutEx = assertThrows(AsyncTimeoutException.class, () -> task.await(Duration.ofMillis(50)));
        assertEquals("slow-task", timeoutEx.taskName());
        assertEquals(Duration.ofMillis(50), timeoutEx.timeout());
        assertTrue(task.isRunning());

        latch.countDown();
        assertEquals("done", task.await());
    }

    @Test
    void cancelsTaskInterruptingVirtualThread() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        AtomicBoolean interrupted = new AtomicBoolean(false);

        Async<String> task = start(() -> {
            started.countDown();
            try {
                Thread.sleep(5000);
            } catch (InterruptedException e) {
                interrupted.set(true);
                throw e;
            }
            return "never";
        });

        assertTrue(started.await(2, TimeUnit.SECONDS));
        assertTrue(task.cancel());

        assertTrue(task.isCancelled());
        assertTrue(task.isDone());

        assertThrows(CancellationException.class, task::await);
    }

    @Test
    void taskScopeCancelsUnfinishedChildTasksOnClose() throws Exception {
        CountDownLatch childStarted = new CountDownLatch(1);
        AtomicBoolean childInterrupted = new AtomicBoolean(false);

        Async<String> childTask;
        try (AsyncScope scope = Async.scope()) {
            childTask = scope.start(() -> {
                childStarted.countDown();
                try {
                    Thread.sleep(5000);
                } catch (InterruptedException e) {
                    childInterrupted.set(true);
                }
                return "result";
            });
            assertTrue(childStarted.await(2, TimeUnit.SECONDS));
        }

        assertTrue(childTask.isCancelled());
    }

    @Test
    void taskScopeRejectsForeignTask() {
        try (AsyncScope scope1 = Async.scope();
             AsyncScope scope2 = Async.scope()) {
            Async<String> foreignTask = scope1.start(() -> "foreign");
            assertThrows(IllegalArgumentException.class, () -> scope2.all(java.util.List.of(foreignTask)));
        }
    }

    @Test
    void scopedOperationExecutesAndCleansUp() {
        String result = Async.scoped(scope -> {
            Async<String> task1 = scope.start(() -> "hello");
            Async<String> task2 = scope.start(() -> "world");
            return task1.await() + " " + task2.await();
        });
        assertEquals("hello world", result);
    }

    @Test
    void customAsyncRuntimeWithAsyncTaskDecoratorPropagatesContext() {
        ThreadLocal<String> context = new ThreadLocal<>();
        context.set("user-123");

        AsyncDecorator decorator = runnable -> {
            String captured = context.get();
            return () -> {
                String previous = context.get();
                context.set(captured);
                try {
                    runnable.run();
                } finally {
                    context.set(previous);
                }
            };
        };

        AsyncRuntime customRuntime = AsyncRuntime.builder()
                .threadNamePrefix("custom-")
                .taskDecorator(decorator)
                .build();

        Async<String> task = customRuntime.start(() -> context.get());
        assertEquals("user-123", task.await());
    }
}
