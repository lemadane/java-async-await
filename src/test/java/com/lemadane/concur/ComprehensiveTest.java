package com.lemadane.concur;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

class ComprehensiveTest {

    @Test
    void testSuccessfulResult() {
        Concur<String> task = Concur.start(() -> "success");
        assertEquals(
          "success",
          task.await());
    }

    @Test
    void testNullResult() {
        Concur<Void> task = Concur.start(() -> null);
        assertNull(
          task.await());
    }

    @Test
    void testRuntimeException() {
        Concur<String> task = Concur.start(
          () -> {
              throw new IllegalArgumentException("runtime exception");
          });
        IllegalArgumentException ex = assertThrows(
          IllegalArgumentException.class,
          () -> task.await());
        assertEquals(
          "runtime exception",
          ex.getMessage());
    }

    @Test
    void testCheckedException() {
        Concur<String> task = Concur.start(
          () -> {
              throw new IOException("checked exception");
          });
        ConcurExecutionException ex = assertThrows(
          ConcurExecutionException.class,
          () -> task.await());
        assertInstanceOf(
          IOException.class,
          ex.getCause());
        assertEquals(
          "checked exception",
          ex.getCause()
            .getMessage());
    }

    @Test
    void testErrorRethrown() {
        Concur<String> task = Concur.start(
          () -> {
              throw new StackOverflowError("error");
          });
        StackOverflowError err = assertThrows(
          StackOverflowError.class,
          () -> task.await());
        assertEquals(
          "error",
          err.getMessage());
    }

    @Test
    void testCancellationBeforeStart()
      throws Exception {
        ConcurRuntime runtime = ConcurRuntime.builder()
          .build();
        Concur<String> task = runtime.createUnstartedTask(
          "unstarted",
          () -> "ok");
        assertTrue(
          task.cancel(true));
        assertTrue(
          task.isCancelled());
        assertTrue(
          task.isDone());
        assertEquals(
          Concur.State.CANCELLED,
          task.lifecycleState());

        task.start(); // Should do nothing
        assertThrows(
          CancellationException.class,
          task::await);
        runtime.close();
    }

    @Test
    void testCancellationWhileRunning()
      throws Exception {
        CountDownLatch running = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Concur<String> task = Concur.start(
          () -> {
              running.countDown();
              release.await();
              return "never";
          });
        assertTrue(
          running.await(
            2,
            TimeUnit.SECONDS));
        assertTrue(
          task.cancel(true));
        assertTrue(
          task.isCancelled());
        assertTrue(
          task.isDone());
        assertEquals(
          Concur.State.CANCELLED,
          task.lifecycleState());
        assertThrows(
          CancellationException.class,
          task::await);
        release.countDown();
    }

    @Test
    void testCancellationAfterCompletion() {
        Concur<String> task = Concur.start(() -> "completed");
        assertEquals(
          "completed",
          task.await());
        assertFalse(
          task.cancel(true));
        assertFalse(
          task.isCancelled());
        assertTrue(
          task.isDone());
    }

    @Test
    void testMultipleCancellationAttempts()
      throws Exception {
        CountDownLatch running = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Concur<String> task = Concur.start(
          () -> {
              running.countDown();
              release.await();
              return "never";
          });
        assertTrue(
          running.await(
            2,
            TimeUnit.SECONDS));
        assertTrue(
          task.cancel(true));
        assertFalse(
          task.cancel(true)); // Second attempt returns false
        release.countDown();
    }

    @Test
    void testMultipleAwaits() {
        Concur<String> task = Concur.start(() -> "val");
        assertEquals(
          "val",
          task.await());
        assertEquals(
          "val",
          task.await());
    }

    @Test
    void testConcurrentAwaits()
      throws Exception {
        CountDownLatch running = new CountDownLatch(1);
        CountDownLatch startAwait = new CountDownLatch(1);
        Concur<String> task = Concur.start(
          () -> {
              running.countDown();
              Thread.sleep(100);
              return "val";
          });
        assertTrue(
          running.await(
            2,
            TimeUnit.SECONDS));

        AtomicReference<String> result1 = new AtomicReference<>();
        AtomicReference<String> result2 = new AtomicReference<>();

        Thread t1 = Thread.ofVirtual()
          .start(
            () -> {
                startAwait.countDown();
                result1.set(
                  task.await());
            });

        Thread t2 = Thread.ofVirtual()
          .start(
            () -> {
                result2.set(
                  task.await());
            });

        t1.join();
        t2.join();

        assertEquals(
          "val",
          result1.get());
        assertEquals(
          "val",
          result2.get());
    }

    @Test
    void testAwaitAfterCancellation() {
        Concur<String> task = Concur.start(
          () -> {
              Thread.sleep(5000);
              return "never";
          });
        task.cancel(true);
        assertThrows(
          CancellationException.class,
          task::await);
    }

    @Test
    void testAwaitAfterFailure() {
        Concur<String> task = Concur.start(
          () -> {
              throw new RuntimeException("failed");
          });
        RuntimeException ex = assertThrows(
          RuntimeException.class,
          () -> task.await());
        assertEquals(
          "failed",
          ex.getMessage());
        RuntimeException ex2 = assertThrows(
          RuntimeException.class,
          () -> task.await());
        assertEquals(
          "failed",
          ex2.getMessage());
    }

    @Test
    void testAwaitAfterSuccess() {
        Concur<String> task = Concur.start(() -> "success");
        assertEquals(
          "success",
          task.await());
        assertEquals(
          "success",
          task.await());
    }

    @Test
    void testRuntimeShutdownAndSubmissionAfterShutdown() {
        ConcurRuntime runtime = ConcurRuntime.builder()
          .build();
        runtime.close();
        assertTrue(
          runtime.isShutdown());

        assertThrows(
          IllegalStateException.class,
          () -> runtime.start(() -> "fail"));
    }

    @Test
    void testCloseEmptyScope() {
        try (ConcurScope scope = Concur.scope()) {
            assertFalse(
              scope.isClosed());
        }
    }

    @Test
    void testCloseScopeWithCompletedTasks() {
        try (ConcurScope scope = Concur.scope()) {
            Concur<String> task = scope.start(() -> "done");
            assertEquals(
              "done",
              task.await());
        }
    }

    @Test
    void testCloseScopeWithRunningTasks()
      throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch interruptedLatch = new CountDownLatch(1);
        AtomicBoolean interrupted = new AtomicBoolean(false);
        Concur<Void> child;
        try (ConcurScope scope = Concur.scope()) {
            child = scope.start(
              () -> {
                  started.countDown();
                  try {
                      Thread.sleep(5000);
                  } catch (InterruptedException e) {
                      interrupted.set(true);
                      interruptedLatch.countDown();
                  }
              });
            assertTrue(
              started.await(
                2,
                TimeUnit.SECONDS));
        }
        assertTrue(
          child.isCancelled());
        assertTrue(
          interruptedLatch.await(
            2,
            TimeUnit.SECONDS));
        assertTrue(
          interrupted.get());
    }

    @Test
    void testCloseScopeMultipleTimesIdempotent() {
        ConcurScope scope = Concur.scope();
        scope.close();
        assertTrue(
          scope.isClosed());
        scope.close(); // safe and idempotent
    }

    @Test
    void testSubmitAfterCloseFails() {
        ConcurScope scope = Concur.scope();
        scope.close();
        assertThrows(
          IllegalStateException.class,
          () -> scope.start(() -> "fail"));
    }

    @Test
    void testNestedScopesBehaveIndependently() {
        try (ConcurScope parent = Concur.scope()) {
            Concur<String> parentTask = parent.start(() -> "parent");
            try (ConcurScope child = Concur.scope()) {
                Concur<String> childTask =
                  child.start(() -> "child");
                assertEquals(
                  "child",
                  childTask.await());
            }
            assertEquals(
              "parent",
              parentTask.await());
        }
    }

    @Test
    void testScopeDeadlockFreeWhenClosedFromInsideChildTask()
      throws Exception {
        CountDownLatch closeDone = new CountDownLatch(1);
        ConcurScope scope = Concur.scope();
        try {
            scope.start(
              () -> {
                  scope.close();
                  closeDone.countDown();
              });
            assertTrue(
              closeDone.await(
                5,
                TimeUnit.SECONDS));
        } finally {
            scope.close();
        }
    }

    @Test
    void testAwaitTimeoutWithoutCancellation()
      throws Exception {
        CountDownLatch running = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Concur<String> task = Concur.start(
          "slow",
          () -> {
              running.countDown();
              release.await();
              return "done";
          });
        assertTrue(
          running.await(
            2,
            TimeUnit.SECONDS));

        assertThrows(
          ConcurTimeoutException.class,
          () -> task.await(
            Duration.ofMillis(50)));
        assertTrue(
          task.isRunning()); // Concur is still running!

        release.countDown();
        assertEquals(
          "done",
          task.await());
    }

    @Test
    void testAwaitTimeoutWithCancellation()
      throws Exception {
        CountDownLatch running = new CountDownLatch(1);
        Concur<String> task = Concur.start(
          "slow",
          () -> {
              running.countDown();
              Thread.sleep(5000);
              return "done";
          });
        assertTrue(
          running.await(
            2,
            TimeUnit.SECONDS));

        assertThrows(
          ConcurTimeoutException.class,
          () -> task.awaitAndCancel(
            Duration.ofMillis(50)));
        assertTrue(
          task.isCancelled()); // The task was cancelled!
    }

    @Test
    void testInvalidTimeoutDurations() {
        Concur<String> task = Concur.start(() -> "val");
        assertThrows(
          IllegalArgumentException.class,
          () -> task.await(
            Duration.ofMillis(-5)));
    }

    @Test
    void testAwaitingThreadInterrupted()
      throws Exception {
        CountDownLatch running = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Concur<String> task = Concur.start(
          () -> {
              running.countDown();
              release.await();
              return "done";
          });
        assertTrue(
          running.await(
            2,
            TimeUnit.SECONDS));

        CountDownLatch interruptedThrown = new CountDownLatch(1);
        Thread awaiter = Thread.ofVirtual()
          .start(
            () -> {
                try {
                    task.await();
                } catch (ConcurInterruptedException e) {
                    interruptedThrown.countDown();
                }
            });

        awaiter.interrupt();
        assertTrue(
          interruptedThrown.await(
            2,
            TimeUnit.SECONDS));
        release.countDown();
    }

    @Test
    void testChildTaskThrowsInterruptedExceptionDoesNotInterruptAwaitingThread() {
        Concur<String> task = Concur.start(
          () -> {
              throw new InterruptedException("child interrupted");
          });

        ConcurExecutionException ex = assertThrows(
          ConcurExecutionException.class,
          () -> task.await());
        assertInstanceOf(
          InterruptedException.class,
          ex.getCause());
        assertFalse(
          Thread.currentThread()
            .isInterrupted()); // Awaiting thread is NOT interrupted!
    }

    @Test
    void testDecoratorCompositionAndOrder() {
        AtomicReference<String> order = new AtomicReference<>("");
        ConcurDecorator d1 = op -> () -> {
            order.accumulateAndGet(
              "1",
              (o, n) -> o + n);
            op.run();
        };
        ConcurDecorator d2 = op -> () -> {
            order.accumulateAndGet(
              "2",
              (o, n) -> o + n);
            op.run();
        };

        ConcurRuntime runtime = ConcurRuntime.builder()
          .taskDecorator(
            d1.andThen(d2))
          .build();

        Concur<Void> task = runtime.start(() -> {});
        task.await();
        assertEquals(
          "12",
          order.get());
        runtime.close();
    }

    @Test
    void testDecoratorFailurePreservesException() {
        ConcurDecorator failingDecorator = op -> {
            throw new RuntimeException("decorator setup failed");
        };

        ConcurRuntime runtime = ConcurRuntime.builder()
          .taskDecorator(failingDecorator)
          .build();

        // Throws immediately during submission
        assertThrows(
          RuntimeException.class,
          () -> runtime.start(() -> "val"));
        runtime.close();
    }

    @Test
    void testResourceOwnershipOwnedExecutorServiceClosed() {
        var executor = Executors.newVirtualThreadPerTaskExecutor();
        ConcurRuntime runtime = ConcurRuntime.builder()
          .executorService(
            executor,
            true)
          .build();

        runtime.close();
        assertTrue(
          executor.isShutdown());
    }

    @Test
    void testResourceOwnershipCallerOwnedExecutorServiceNotClosed() {
        var executor = Executors.newVirtualThreadPerTaskExecutor();
        ConcurRuntime runtime = ConcurRuntime.builder()
          .executorService(
            executor,
            false)
          .build();

        runtime.close();
        assertFalse(
          executor.isShutdown());
        executor.close();
    }
}
