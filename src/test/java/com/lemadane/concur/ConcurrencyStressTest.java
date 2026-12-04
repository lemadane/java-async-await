package com.lemadane.concur;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import com.lemadane.concur.Concur;
import com.lemadane.concur.ConcurDecorator;
import com.lemadane.concur.ConcurRuntime;
import com.lemadane.concur.ConcurScope;
import com.lemadane.concur.ConcurTimeoutException;

import java.time.Duration;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

@Tag("stress")
class ConcurrencyStressTest {

    static int getIterations() {
        return Integer.getInteger("stressIterations", 5000);
    }

    @Test
    void testScopeConcurCloseRace() throws Exception {
        int iterations = getIterations();
        for (int i = 0; i < iterations; i++) {
            ConcurScope scope = Concur.scope();
            CountDownLatch startClose = new CountDownLatch(1);
            Thread closer = Thread.ofVirtual().start(() -> {
                try {
                    startClose.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                scope.close();
            });

            Thread submitter = Thread.ofVirtual().start(() -> {
                try {
                    scope.start(() -> "val");
                } catch (IllegalStateException e) {
                    // Expected if scope is already closed/closing
                }
            });

            startClose.countDown();
            closer.join();
            submitter.join();
        }
    }

    @Test
    void testCancelCompleteRace() throws Exception {
        int iterations = getIterations();
        for (int i = 0; i < iterations; i++) {
            CountDownLatch started = new CountDownLatch(1);
            Concur<String> task = Concur.start(() -> {
                started.countDown();
                return "result";
            });
            Thread canceller = Thread.ofVirtual().start(() -> {
                task.cancel(true);
            });
            try {
                task.await();
            } catch (CancellationException ce) {
                // Expected if cancelled
            }
            canceller.join();
        }
    }

    @Test
    void testTimeoutCompleteRace() throws Exception {
        int iterations = getIterations();
        for (int i = 0; i < iterations; i++) {
            Concur<String> task = Concur.start(() -> "result");
            Thread timeouts = Thread.ofVirtual().start(() -> {
                try {
                    task.await(Duration.ofNanos(1));
                } catch (ConcurTimeoutException e) {
                    // Expected
                }
            });
            try {
                task.await();
            } catch (CancellationException ce) {
                // Expected
            }
            timeouts.join();
        }
    }

    @Test
    void testThousandsOfShortTasks() throws Exception {
        int count = getIterations();
        Concur<?>[] tasks = new Concur<?>[count];
        for (int i = 0; i < count; i++) {
            tasks[i] = Concur.start(() -> "val");
        }
        for (int i = 0; i < count; i++) {
            assertEquals("val", tasks[i].await());
        }
    }

    @Test
    void testConcurrentCallsToAwait() throws Exception {
        int count = 100;
        Concur<String> task = Concur.start(() -> {
            Thread.sleep(50);
            return "val";
        });
        CountDownLatch latch = new CountDownLatch(count);
        AtomicBoolean success = new AtomicBoolean(true);
        for (int i = 0; i < count; i++) {
            Thread.ofVirtual().start(() -> {
                try {
                    if (!"val".equals(task.await())) {
                        success.set(false);
                    }
                } catch (Exception e) {
                    success.set(false);
                } finally {
                    latch.countDown();
                }
            });
        }
        assertTrue(latch.await(5, TimeUnit.SECONDS));
        assertTrue(success.get());
    }

    @Test
    void testRuntimeShutdownDuringSubmission() throws Exception {
        ConcurRuntime runtime = ConcurRuntime.builder().build();
        int count = 1000;
        CountDownLatch shutdownLatch = new CountDownLatch(1);
        Thread closer = Thread.ofVirtual().start(() -> {
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            runtime.close();
            shutdownLatch.countDown();
        });

        for (int i = 0; i < count; i++) {
            try {
                runtime.start(() -> "val");
            } catch (IllegalStateException e) {
                // Expected after shutdown
            }
        }
        closer.join();
    }

    @Test
    void testContextIsolationUnderHighConcurrency() throws Exception {
        int count = getIterations();
        ThreadLocal<String> threadLocal = new ThreadLocal<>();
        ConcurDecorator decorator = op -> {
            String context = threadLocal.get();
            return () -> {
                String prev = threadLocal.get();
                threadLocal.set(context);
                try {
                    op.run();
                } finally {
                    threadLocal.set(prev);
                }
            };
        };
        ConcurRuntime runtime = ConcurRuntime.builder()
                .taskDecorator(decorator)
                .build();

        Concur<?>[] tasks = new Concur<?>[count];
        for (int i = 0; i < count; i++) {
            threadLocal.set("context-" + i);
            final int index = i;
            tasks[i] = runtime.start(() -> {
                assertEquals("context-" + index, threadLocal.get());
                return "ok";
            });
        }
        threadLocal.remove();

        for (int i = 0; i < count; i++) {
            assertEquals("ok", tasks[i].await());
        }
        runtime.close();
    }

    @Test
    void testCancelFailRace() throws Exception {
        int iterations = getIterations();
        for (int i = 0; i < iterations; i++) {
            CountDownLatch started = new CountDownLatch(1);
            Concur<String> task = Concur.start(() -> {
                started.countDown();
                throw new RuntimeException("fail");
            });
            Thread canceller = Thread.ofVirtual().start(() -> {
                task.cancel(true);
            });
            try {
                task.await();
            } catch (RuntimeException ce) {
                // Expected either cancellation or runtime exception
            }
            canceller.join();
        }
    }

    @Test
    void testListenerRegistrationCompletionRace() throws Exception {
        int iterations = getIterations();
        for (int i = 0; i < iterations; i++) {
            ConcurRuntime runtime = ConcurRuntime.builder().build();
            Concur<String> task = runtime.createUnstartedTask("race", () -> "ok");

            java.util.concurrent.atomic.AtomicInteger count = new java.util.concurrent.atomic.AtomicInteger(0);
            CountDownLatch listenerLatch = new CountDownLatch(1);

            Thread registrationThread = Thread.ofVirtual().start(() -> {
                task.onComplete(() -> {
                    count.incrementAndGet();
                    listenerLatch.countDown();
                });
            });

            Thread completionThread = Thread.ofVirtual().start(() -> {
                task.start();
            });

            registrationThread.join();
            completionThread.join();

            try {
                task.await();
            } catch (Exception e) {
                // Ignore exceptions during race
            }

            assertTrue(listenerLatch.await(5, TimeUnit.SECONDS), "Listener did not execute in time");
            assertEquals(1, count.get(), "Listener must run exactly once");
            runtime.close();
        }
    }

    @Test
    void testDecoratorFailureCancellationRace() throws Exception {
        int iterations = getIterations();
        for (int i = 0; i < iterations; i++) {
            LifecycleAndListenerTest.TestDecorator decorator = new LifecycleAndListenerTest.TestDecorator();
            decorator.setupFailed.set(true);
            ConcurRuntime runtime = ConcurRuntime.builder().taskDecorator(decorator).build();

            Concur<String> task = runtime.createUnstartedTask("race", () -> "ok");

            Thread canceller = Thread.ofVirtual().start(() -> {
                task.cancel(true);
            });

            Thread starter = Thread.ofVirtual().start(() -> {
                task.start();
            });

            canceller.join();
            starter.join();

            try {
                task.await();
            } catch (RuntimeException ex) {
                // Expected
            }

            assertTrue(task.isDone());
            runtime.close();
        }
    }

    @Test
    void testAwaitedTaskStatusInstantConsistency() throws Exception {
        int iterations = getIterations();
        for (int i = 0; i < iterations; i++) {
            ConcurRuntime runtime = ConcurRuntime.builder().build();
            Concur<String> task = runtime.start(() -> "value");

            assertEquals("value", task.await());

            // Immediately check status
            assertTrue(task.isDone(), "task.isDone() must be true immediately after await returns");
            assertNotEquals(Concur.State.RUNNING, task.lifecycleState(), "task state must not be RUNNING after await returns");
            assertNotEquals(Concur.State.CREATED, task.lifecycleState(), "task state must not be CREATED after await returns");

            runtime.close();
        }
    }
}
