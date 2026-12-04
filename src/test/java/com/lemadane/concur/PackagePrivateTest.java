package com.lemadane.concur;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import com.lemadane.concur.Concur;
import com.lemadane.concur.ConcurDecorator;
import com.lemadane.concur.ConcurExecutionException;
import com.lemadane.concur.ConcurInterruptedException;
import com.lemadane.concur.ConcurRuntime;
import com.lemadane.concur.ConcurScope;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(10)
class PackagePrivateTest {
    @Test
    void timeoutConversionValidatesAndSaturates() {
        assertEquals(0, Concur.toNanosSafe(Duration.ZERO));
        assertEquals(123, Concur.toNanosSafe(Duration.ofNanos(123)));
        assertEquals(Long.MAX_VALUE, Concur.toNanosSafe(Duration.ofSeconds(Long.MAX_VALUE)));
        assertThrows(IllegalArgumentException.class, () -> Concur.toNanosSafe(Duration.ofNanos(-1)));
        assertThrows(NullPointerException.class, () -> Concur.toNanosSafe(null));
    }

    @Test
    void managedFuturePublishesSuccessFailureAndCancellationOnce() {
        Concur<String> success = new Concur<>(" ", () -> "value", task -> () -> task.futureTask().run());
        AtomicInteger calls = new AtomicInteger();
        success.onComplete(calls::incrementAndGet);
        success.start();
        success.completeFromFuture(success.futureTask());
        success.notifyListeners();
        assertEquals("anonymous", success.name);
        assertEquals("value", success.await());
        assertEquals(Concur.State.SUCCESS, success.determineTerminalState(success.futureTask()));
        assertEquals(1, calls.get());
        assertTrue(success.completionListeners.isEmpty());
        assertTrue(success.isRunnerStarted());
        success.awaitRunnerTermination();
        success.awaitListenerDispatch();
        assertEquals(0, success.runnerTerminated.getCount());

        Concur<String> failure = new Concur<>("failure", () -> "unused", task -> () -> {});
        Exception cause = new Exception("failure");
        failure.futureTask().fail(cause);
        assertEquals(Concur.State.FAILED, failure.determineTerminalState(failure.futureTask()));
        assertSame(cause, assertThrows(ConcurExecutionException.class, failure::await).getCause());
        failure.abandonRunner();
        assertEquals(0, failure.runnerTerminated.getCount());

        Concur<String> cancelled = new Concur<>(null, () -> "unused", task -> () -> {});
        cancelled.cancel();
        assertEquals(Concur.State.CANCELLED, cancelled.determineTerminalState(cancelled.futureTask()));
        cancelled.awaitRunnerTermination();
    }

    @Test
    void listenerFailureDoesNotSkipOtherListenersAndSelfAwaitWorks() {
        Concur<String> task = new Concur<>("listeners", () -> "value", t -> () -> t.futureTask().run());
        AtomicInteger calls = new AtomicInteger();
        task.onComplete(() -> { throw new IllegalStateException("listener failure"); });
        var observed = new java.util.concurrent.atomic.AtomicReference<String>();
        task.onComplete(() -> {
            observed.set(task.await());
            calls.incrementAndGet();
        });
        task.start();
        assertEquals(1, calls.get());
        assertEquals("value", observed.get());
        assertEquals(0, task.listenerDispatchDone.getCount());
    }

    @Test
    void runtimeHelpersPreserveExceptionsAndValidateCollections() {
        Exception checked = new Exception("checked");
        Error error = new AssertionError("error");
        Throwable other = new Throwable("other");
        assertSame(checked, assertThrows(Exception.class, () -> ConcurRuntime.throwException(checked)));
        assertSame(error, assertThrows(Error.class, () -> ConcurRuntime.throwException(error)));
        assertSame(other, assertThrows(RuntimeException.class, () -> ConcurRuntime.throwException(other)).getCause());
        assertDoesNotThrow(() -> ConcurRuntime.requireNonNullElements(List.of()));
        assertThrows(NullPointerException.class,
                () -> ConcurRuntime.requireNonNullElements(Arrays.asList((Concur<?>) null)));
        try (ConcurRuntime runtime = new ConcurRuntime(new ConcurRuntime.Builder())) {
            Concur<String> task = runtime.createUnstartedTask("cancel", () -> "unused");
            ConcurRuntime.cancelAll(List.of(task));
            assertTrue(task.isCancelled());
            runtime.registerTask(task);
            assertTrue(runtime.liveTasks.isEmpty());
        }
    }

    @Test
    void runtimeConstructorSnapshotsBuilderConfiguration() {
        ConcurRuntime.Builder builder = new ConcurRuntime.Builder();
        ConcurDecorator decorator = operation -> operation;
        Thread.UncaughtExceptionHandler handler = (thread, failure) -> {};
        builder.threadNamePrefix("configured-").taskDecorator(decorator).uncaughtExceptionHandler(handler);
        try (ConcurRuntime runtime = new ConcurRuntime(builder)) {
            builder.threadNamePrefix("changed-").taskDecorator(ConcurDecorator.identity());
            assertEquals("configured-", runtime.threadNamePrefix);
            assertSame(decorator, runtime.taskDecorator);
            assertSame(handler, runtime.uncaughtExceptionHandler);
            assertFalse(runtime.ownsExecutor);
            assertNull(runtime.executorService);
            assertFalse(runtime.shutdown);
            Concur<String> task = runtime.createUnstartedTask("name", () -> "value");
            assertEquals("configured-name-1", task.executingThread().getName());
            task.start();
            assertEquals("value", task.await());
            assertTrue(runtime.liveTasks.isEmpty());
        }
    }

    @Test
    void deferredTasksCannotStartAfterRuntimeClose() {
        try (var executor = Executors.newSingleThreadExecutor()) {
            for (ConcurRuntime runtime : List.of(new ConcurRuntime(new ConcurRuntime.Builder()),
                    ConcurRuntime.builder().executorService(executor, false).build())) {
                Concur<String> task = runtime.createUnstartedTask("deferred", () -> "unexpected");
                runtime.close();
                assertThrows(IllegalStateException.class, runtime::ensureNotShutdown);
                assertThrows(IllegalStateException.class, task::start);
                assertEquals(Concur.State.FAILED, task.lifecycleState());
                assertThrows(IllegalStateException.class, task::await);
                assertTrue(runtime.liveTasks.isEmpty());
            }
        }
    }

    @Test
    void scopeOwnershipAndCleanupRetainCancelledRunningChildren() throws Exception {
        try (ConcurRuntime runtime = ConcurRuntime.builder().build()) {
            ConcurScope scope = runtime.scope();
            CountDownLatch running = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            Concur<String> child = scope.start(() -> {
                running.countDown();
                boolean done = false;
                while (!done) {
                    try {
                        release.await();
                        done = true;
                    } catch (InterruptedException ignored) {
                        // Deliberately keep running after cancellation.
                    }
                }
                return "done";
            });
            try {
                assertTrue(running.await(2, TimeUnit.SECONDS));
                assertEquals(scope.id, child.ownerScopeId());
                scope.validateTaskOwner(child);
                scope.verifyScopeOwnership(List.of(child));
                Concur<String> foreign = runtime.createUnstartedTask("foreign", () -> "unused");
                assertThrows(IllegalArgumentException.class, () -> scope.validateTaskOwner(foreign));
                assertThrows(NullPointerException.class, () -> scope.validateTaskOwner(null));
                scope.verifyScopeOwnership(null);
                scope.cleanSettledTasks(null);
                child.cancel();
                assertThrows(CancellationException.class, () -> child.await());
                scope.cleanSettledTasks(List.of(child));
                assertTrue(scope.tasks.contains(child), "Cancelled runner still belongs to the scope");
            } finally {
                release.countDown();
                child.awaitRunnerTermination();
                scope.cleanSettledTasks(List.of(child));
                assertTrue(scope.tasks.isEmpty());
                scope.close();
            }
        }
    }

    @Test
    void interruptedCloseStillJoinsChildrenAndPublishesClosedState() throws Exception {
        try (ConcurRuntime runtime = ConcurRuntime.builder().build()) {
            ConcurScope scope = runtime.scope();
            CountDownLatch running = new CountDownLatch(1);
            CountDownLatch cancelled = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            Concur<Void> child = scope.start(() -> {
                running.countDown();
                while (release.getCount() != 0) {
                    try {
                        release.await();
                    } catch (InterruptedException ignored) {
                        cancelled.countDown();
                    }
                }
            });
            assertTrue(running.await(2, TimeUnit.SECONDS));
            var closeResult = new java.util.concurrent.CompletableFuture<Boolean>();
            Thread closer = Thread.ofVirtual().start(() -> {
                try {
                    scope.close();
                    closeResult.complete(Thread.currentThread().isInterrupted());
                } catch (ConcurInterruptedException expected) {
                    closeResult.complete(Thread.currentThread().isInterrupted());
                } catch (Throwable failure) {
                    closeResult.completeExceptionally(failure);
                }
            });
            try {
                assertTrue(cancelled.await(2, TimeUnit.SECONDS));
                closer.interrupt();
                assertThrows(java.util.concurrent.TimeoutException.class,
                        () -> closeResult.get(100, TimeUnit.MILLISECONDS),
                        "Interrupted close must still wait for the running child");
            } finally {
                release.countDown();
            }
            assertTrue(closeResult.get(2, TimeUnit.SECONDS));
            assertEquals(0, child.runnerTerminated.getCount());
            assertEquals(ConcurScope.ScopeState.CLOSED, scope.state);
            assertEquals(0, scope.closeLatch.getCount());
            scope.close();
        }
    }
}
