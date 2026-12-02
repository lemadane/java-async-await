package com.lemadane.async.await;

import org.junit.jupiter.api.Test;

import com.lemadane.async.await.Async;
import com.lemadane.async.await.AsyncInterruptedException;
import com.lemadane.async.await.AsyncRuntime;
import com.lemadane.async.await.AsyncScope;
import com.lemadane.async.await.AsyncTimeoutException;

import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regression tests for audit findings: interrupt-driven cancellation in combinators,
 * start() failure handling, scope close semantics, and runtime shutdown cleanup.
 */
class RegressionFixTest {

    static Async<String> interruptibleSleeper(CountDownLatch interrupted) {
        return Async.start(() -> {
            try {
                Thread.sleep(30_000);
            } catch (InterruptedException e) {
                if (interrupted != null) {
                    interrupted.countDown();
                }
                Thread.currentThread().interrupt();
            }
            return "done";
        });
    }

    @Test
    void interruptedAllCancelsParticipants() throws Exception {
        CountDownLatch interrupted = new CountDownLatch(2);
        Async<String> t1 = interruptibleSleeper(interrupted);
        Async<String> t2 = interruptibleSleeper(interrupted);

        AtomicBoolean threw = new AtomicBoolean(false);
        Thread awaitingThread = new Thread(() -> {
            try {
                Async.all(Arrays.asList(t1, t2));
            } catch (AsyncInterruptedException e) {
                threw.set(true);
            }
        });
        awaitingThread.start();
        Thread.sleep(200);
        awaitingThread.interrupt();
        awaitingThread.join(5000);

        assertTrue(threw.get(), "all() should throw AsyncInterruptedException");
        assertTrue(interrupted.await(2, TimeUnit.SECONDS), "participants should be cancelled on interruption");
        assertTrue(t1.isCancelled() && t2.isCancelled());
    }

    @Test
    void interruptedAnyCancelsParticipants() throws Exception {
        CountDownLatch interrupted = new CountDownLatch(1);
        Async<String> t1 = interruptibleSleeper(interrupted);

        AtomicBoolean threw = new AtomicBoolean(false);
        Thread awaitingThread = new Thread(() -> {
            try {
                Async.any(List.of(t1));
            } catch (AsyncInterruptedException e) {
                threw.set(true);
            }
        });
        awaitingThread.start();
        Thread.sleep(200);
        awaitingThread.interrupt();
        awaitingThread.join(5000);

        assertTrue(threw.get());
        assertTrue(interrupted.await(2, TimeUnit.SECONDS));
    }

    @Test
    void interruptedRaceAndAllSettledCancelParticipants() throws Exception {
        CountDownLatch interrupted = new CountDownLatch(2);
        Async<String> t1 = interruptibleSleeper(interrupted);
        Async<String> t2 = interruptibleSleeper(interrupted);

        Thread awaitingThread = new Thread(() -> {
            assertThrows(AsyncInterruptedException.class, () -> Async.race(Arrays.asList(t1, t2)));
        });
        awaitingThread.start();
        Thread.sleep(200);
        awaitingThread.interrupt();
        awaitingThread.join(5000);
        assertTrue(interrupted.await(2, TimeUnit.SECONDS), "race() should cancel participants on interruption");

        CountDownLatch interrupted2 = new CountDownLatch(1);
        Async<String> t3 = interruptibleSleeper(interrupted2);
        Thread awaitingThread2 = new Thread(() -> {
            assertThrows(AsyncInterruptedException.class, () -> Async.allSettled(List.of(t3)));
        });
        awaitingThread2.start();
        Thread.sleep(200);
        awaitingThread2.interrupt();
        awaitingThread2.join(5000);
        assertTrue(interrupted2.await(2, TimeUnit.SECONDS), "allSettled() should cancel participants on interruption");
    }

    @Test
    void startFailureMarksTaskFailedAndUnblocksAwaiters() throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        AsyncRuntime runtime = AsyncRuntime.builder()
                .executorService(executor, false)
                .build();
        Async<String> task = runtime.createUnstartedTask("doomed", () -> "never");
        executor.shutdownNow();

        assertThrows(RejectedExecutionException.class, task::start);
        assertEquals(Async.State.FAILED, task.lifecycleState());
        assertTrue(task.isDone());
        assertThrows(RejectedExecutionException.class, task::await);
    }

    @Test
    void scopeCloseJoinsUncooperativeCancelledChild() throws Exception {
        AsyncRuntime runtime = AsyncRuntime.builder().build();
        AtomicBoolean childFinished = new AtomicBoolean(false);
        CountDownLatch childRunning = new CountDownLatch(1);
        AsyncScope scope = runtime.scope();
        {
            scope.start("uncooperative", () -> {
                childRunning.countDown();
                try {
                    // Swallow interrupts and keep working past cancellation
                    long deadline = System.currentTimeMillis() + 400;
                    while (System.currentTimeMillis() < deadline) {
                        try {
                            Thread.sleep(50);
                        } catch (InterruptedException ignored) {
                        }
                    }
                } finally {
                    childFinished.set(true);
                }
                return "done";
            });
            assertTrue(childRunning.await(2, TimeUnit.SECONDS), "child should be running before close");
            scope.close();
            assertTrue(childFinished.get(),
                    "close() must join the physical runner, not just the cancelled FutureTask");
        }
    }

    @Test
    void concurrentScopeCloseCallersWaitForClosure() throws Exception {
        AsyncRuntime runtime = AsyncRuntime.builder().build();
        CountDownLatch childRunning = new CountDownLatch(1);
        AsyncScope scope = runtime.scope();
        scope.start("slow", () -> {
            childRunning.countDown();
            // Ignore interrupts so cancellation does not shorten execution
            long deadline = System.currentTimeMillis() + 400;
            while (System.currentTimeMillis() < deadline) {
                try {
                    Thread.sleep(50);
                } catch (InterruptedException ignored) {
                }
            }
            return "done";
        });

        childRunning.await(2, TimeUnit.SECONDS);
        Thread firstCloser = new Thread(scope::close);
        firstCloser.start();
        Thread.sleep(50); // ensure first closer is in CLOSING state
        long start = System.nanoTime();
        scope.close();
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;
        firstCloser.join(5000);

        assertTrue(scope.isClosed());
        assertTrue(elapsedMs >= 100, "second close() should wait for the first close to finish, took " + elapsedMs + "ms");
    }

    @Test
    void runtimeCloseCancelsQueuedTasksOnOwnedExecutor() throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        AsyncRuntime runtime = AsyncRuntime.builder()
                .executorService(executor, true)
                .build();

        CountDownLatch blockerStarted = new CountDownLatch(1);
        Async<String> blocker = runtime.start("blocker", () -> {
            blockerStarted.countDown();
            Thread.sleep(30_000);
            return "blocking";
        });
        blockerStarted.await(2, TimeUnit.SECONDS);
        Async<String> queued = runtime.start("queued", () -> "never-ran");

        runtime.close();

        assertTrue(blocker.isCancelled());
        assertTrue(queued.isCancelled(), "queued task must be cancelled so awaiters unblock");
        assertThrows(java.util.concurrent.CancellationException.class, queued::await);
    }

    @Test
    void combinatorsRejectNullCollectionsAndElementsConsistently() {
        assertThrows(IllegalArgumentException.class, () -> Async.all(null));
        assertThrows(IllegalArgumentException.class, () -> Async.any(null));
        assertThrows(IllegalArgumentException.class, () -> Async.race(null));
        assertThrows(IllegalArgumentException.class, () -> Async.allSettled(null));

        assertTrue(Async.all(Collections.emptyList()).isEmpty());
        assertTrue(Async.allSettled(Collections.emptyList()).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> Async.any(Collections.emptyList()));
        assertThrows(IllegalArgumentException.class, () -> Async.race(Collections.emptyList()));

        assertThrows(NullPointerException.class, () -> Async.all(Arrays.asList(Async.start(() -> "x"), null)));
        assertThrows(NullPointerException.class, () -> Async.any(Arrays.asList(null, Async.start(() -> "x"))));
    }

    @Test
    void runnableUnstartedTaskOverload() {
        AsyncRuntime runtime = AsyncRuntime.builder().build();
        AtomicBoolean ran = new AtomicBoolean(false);
        Async<Void> task = runtime.createUnstartedTask("lazy-runnable", (Runnable) () -> ran.set(true));
        assertEquals(Async.State.CREATED, task.lifecycleState());
        task.start();
        task.await();
        assertTrue(ran.get());
        assertEquals(Async.State.SUCCESS, task.lifecycleState());
    }

    @Test
    void awaitReturnsAfterOnCompleteListenersRan() {
        CountDownLatch listenerRan = new CountDownLatch(1);
        Async<String> task = Async.start(() -> "value");
        task.onComplete(listenerRan::countDown);
        assertEquals("value", task.await());
        assertEquals(0, listenerRan.getCount(), "listener must have run before await() returns");
    }

    @Test
    void awaitWithTimeoutSurvivesSlowTask() {
        Async<String> slow = Async.start(() -> {
            Thread.sleep(5000);
            return "late";
        });
        assertThrows(AsyncTimeoutException.class, () -> slow.await(Duration.ofMillis(50)));
        assertFalse(slow.isCancelled(), "plain await with timeout must not cancel the task");
        slow.cancel(true);
    }
}
