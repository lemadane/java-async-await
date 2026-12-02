package example.e2e;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.lemadane.async.await.*;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Application boundary regressions against the library dependency, using only public APIs. */
@Tag("e2e")
@Timeout(10)
class ApiContractEndToEndTest {
    enum Outcome { SUCCESS, FAILURE, CANCELLED }

    static void waitFor(CountDownLatch latch) {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) throw new AssertionError("Gate was not released");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }

    @ParameterizedTest @EnumSource(Outcome.class)
    void timedAwaitBoundsListenerWaitForEveryOutcomeAndGetRemainsResultOnly(Outcome outcome) throws Exception {
        CountDownLatch listenerEntered = new CountDownLatch(1);
        CountDownLatch releaseListener = new CountDownLatch(1);
        IOException failure = new IOException("backend failed");
        try (AsyncRuntime runtime = AsyncRuntime.builder().build();
             ExecutorService callers = Executors.newVirtualThreadPerTaskExecutor()) {
            Async<String> task = runtime.createUnstartedTask("order", () -> {
                if (outcome == Outcome.FAILURE) throw failure;
                return "paid";
            });
            task.onComplete(() -> {
                listenerEntered.countDown();
                waitFor(releaseListener);
            });
            try {
                Future<?> producer = callers.submit(() -> {
                    if (outcome == Outcome.CANCELLED) task.cancel(); else task.start();
                });
                assertTrue(listenerEntered.await(3, TimeUnit.SECONDS));
                assertTrue(task.isDone());
                switch (outcome) {
                    case SUCCESS -> assertEquals("paid", task.get(0, TimeUnit.NANOSECONDS));
                    case FAILURE -> assertSame(failure, assertThrows(ExecutionException.class,
                            () -> task.get(0, TimeUnit.NANOSECONDS)).getCause());
                    case CANCELLED -> assertThrows(CancellationException.class,
                            () -> task.get(0, TimeUnit.NANOSECONDS));
                }
                Future<AsyncTimeoutException> timed = callers.submit(() ->
                        assertThrows(AsyncTimeoutException.class, () -> task.await(Duration.ofMillis(30))));
                assertEquals("order", timed.get(2, TimeUnit.SECONDS).taskName());
                // Blocking await must wait for the same listeners for all three outcomes.
                CountDownLatch awaiting = new CountDownLatch(1);
                Future<?> untimed = callers.submit(() -> {
                    awaiting.countDown();
                    switch (outcome) {
                        case SUCCESS -> assertEquals("paid", task.await());
                        case FAILURE -> assertSame(failure, assertThrows(AsyncExecutionException.class, task::await).getCause());
                        case CANCELLED -> assertThrows(CancellationException.class, task::await);
                    }
                });
                assertTrue(awaiting.await(3, TimeUnit.SECONDS));
                assertThrows(TimeoutException.class, () -> untimed.get(50, TimeUnit.MILLISECONDS));
                releaseListener.countDown();
                producer.get(3, TimeUnit.SECONDS);
                untimed.get(3, TimeUnit.SECONDS);
            } finally { releaseListener.countDown(); }
        }
    }

    @ParameterizedTest @ValueSource(ints = {0, 1, 2})
    void scopeDoesNotRepeatHandledFailureWhileItsRunnerIsStillFinishing(int awaitMode) throws Exception {
        CountDownLatch finishOperation = new CountDownLatch(1);
        CountDownLatch handled = new CountDownLatch(1);
        CountDownLatch releaseListener = new CountDownLatch(1);
        IllegalStateException failure = new IllegalStateException("payment rejected");
        AtomicReference<Throwable> observed = new AtomicReference<>();
        AsyncScope scope = Async.scope();
        try (ExecutorService callers = Executors.newVirtualThreadPerTaskExecutor()) {
            Async<String> task = scope.start(() -> { finishOperation.await(); throw failure; });
            task.onComplete(() -> {
                try {
                    switch (awaitMode) {
                        case 0 -> task.await();
                        case 1 -> task.await(Duration.ofSeconds(1));
                        case 2 -> task.awaitAndCancel(Duration.ofSeconds(1));
                        default -> throw new AssertionError();
                    }
                } catch (Throwable e) { observed.set(e); }
                handled.countDown();
                waitFor(releaseListener);
            });
            try {
                finishOperation.countDown();
                assertTrue(handled.await(3, TimeUnit.SECONDS));
                assertSame(failure, observed.get());
                assertTrue(task.isExecuting());
                Future<?> closing = callers.submit(scope::close);
                assertThrows(TimeoutException.class, () -> closing.get(50, TimeUnit.MILLISECONDS));
                releaseListener.countDown();
                closing.get(3, TimeUnit.SECONDS); // Must join without reporting the failure again.
                assertTrue(scope.isClosed());
                assertFalse(task.isExecuting());
            } finally { releaseListener.countDown(); }
        } finally { scope.close(); }
    }

    @Test
    void listenerTimeoutDoesNotMarkAnUnobservedBusinessFailureAsHandled() throws Exception {
        CountDownLatch complete = new CountDownLatch(1);
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        IllegalArgumentException failure = new IllegalArgumentException("bad order");
        AsyncScope scope = Async.scope();
        try {
            Async<String> task = scope.start(() -> { complete.await(); throw failure; });
            task.onComplete(() -> { entered.countDown(); waitFor(release); });
            complete.countDown();
            assertTrue(entered.await(3, TimeUnit.SECONDS));
            assertThrows(AsyncTimeoutException.class, () -> task.await(Duration.ZERO));
            release.countDown();
            assertSame(failure, assertThrows(IllegalArgumentException.class, scope::close));
        } finally { release.countDown(); scope.close(); }
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void interruptedInstanceAwaitLeavesScopeFailureUnobserved(boolean timed) throws Exception {
        CountDownLatch complete = new CountDownLatch(1);
        CountDownLatch listenerEntered = new CountDownLatch(1);
        CountDownLatch releaseListener = new CountDownLatch(1);
        IllegalStateException failure = new IllegalStateException("unconsumed failure");
        AsyncScope scope = Async.scope();
        try {
            Async<String> async = scope.start(() -> { complete.await(); throw failure; });
            async.onComplete(() -> { listenerEntered.countDown(); waitFor(releaseListener); });
            complete.countDown();
            assertTrue(listenerEntered.await(3, TimeUnit.SECONDS));
            Thread.currentThread().interrupt();
            try {
                assertThrows(AsyncInterruptedException.class, () -> {
                    if (timed) async.await(Duration.ofSeconds(1));
                    else async.await();
                });
                assertTrue(Thread.currentThread().isInterrupted());
            } finally {
                Thread.interrupted();
            }
            releaseListener.countDown();
            assertSame(failure, assertThrows(IllegalStateException.class, scope::close));
        } finally {
            releaseListener.countDown();
            scope.close();
        }
    }

    @Test
    void configuredRuntimeScopedUsesItsDecoratorAndClosesOnFailure() {
        ThreadLocal<String> tenant = new ThreadLocal<>();
        AsyncDecorator decorator = work -> () -> {
            tenant.set("tenant-A");
            try { work.run(); } finally { tenant.remove(); }
        };
        try (AsyncRuntime runtime = AsyncRuntime.builder().taskDecorator(decorator).build()) {
            assertEquals("tenant-A", runtime.scoped(scope -> scope.start(tenant::get).await()));
            AtomicReference<AsyncScope> scopeRef = new AtomicReference<>();
            IOException failure = new IOException("request failed");
            assertSame(failure, assertThrows(AsyncExecutionException.class, () -> runtime.scoped(scope -> {
                scopeRef.set(scope);
                throw failure;
            })).getCause());
            assertTrue(scopeRef.get().isClosed());
            assertThrows(NullPointerException.class, () -> runtime.scoped(null));
        }
    }

    @Test
    void ordinaryTypedListsWorkThroughAllFacadesAndSnapshotsAreImmutable() {
        try (AsyncRuntime runtime = AsyncRuntime.builder().build(); AsyncScope scope = runtime.scope()) {
            List<Async<String>> tasks = List.of(scope.start(() -> "quote"));
            assertEquals(List.of("quote"), Async.all(tasks));
            assertEquals("quote", Async.any(tasks));
            assertEquals("quote", Async.race(tasks));
            assertEquals(tasks, Async.allSettled(tasks));
            assertEquals(List.of("quote"), runtime.all(tasks));
            assertEquals("quote", runtime.any(tasks));
            assertEquals("quote", runtime.race(tasks));
            assertEquals(tasks, runtime.allSettled(tasks));
            assertEquals(List.of("quote"), scope.all(tasks));
            assertEquals("quote", scope.any(tasks));
            assertEquals("quote", scope.race(tasks));
            assertEquals(tasks, scope.allSettled(tasks));
            assertThrows(UnsupportedOperationException.class, () -> scope.allSettled(tasks).clear());
            List<AsyncOutcome<String>> expected = List.of(new AsyncOutcome.Success<>("quote"));
            assertEquals(expected, Async.settledResults(tasks));
            assertEquals(expected, runtime.settledResults(tasks));
            assertEquals(expected, scope.settledResults(tasks));
        }
    }

    @Test
    void settledSnapshotsRetainNullSuccessOriginalFailureAndCancellation() {
        try (AsyncRuntime runtime = AsyncRuntime.builder().build(); AsyncScope scope = runtime.scope()) {
            IOException cause = new IOException("offline");
            Async<String> success = scope.start(() -> (String) null);
            Async<String> failure = scope.start(() -> { throw cause; });
            Async<String> cancelled = scope.start(() -> { new CountDownLatch(1).await(); return "late"; });
            cancelled.cancel();
            List<Async<String>> tasks = List.of(success, failure, cancelled);
            List<AsyncOutcome<String>> result = scope.settledResults(tasks);
            assertEquals(new AsyncOutcome.Success<String>(null), result.get(0));
            assertEquals(new AsyncOutcome.Failure<String>(cause), result.get(1));
            assertEquals(new AsyncOutcome.Cancelled<String>(), result.get(2));
            assertEquals(List.of(Future.State.SUCCESS, Future.State.FAILED, Future.State.CANCELLED),
                    result.stream().map(AsyncOutcome::state).toList());
            assertThrows(UnsupportedOperationException.class, result::clear);
            assertThrows(NullPointerException.class, () -> new AsyncOutcome.Failure<>(null));
            assertEquals(List.of(), runtime.settledResults(List.of()));
        }
    }

    @Test
    void physicalExecutionRemainsVisibleAfterCancellation() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch interrupted = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try (AsyncScope scope = Async.scope()) {
            Async<String> task = scope.start(() -> {
                entered.countDown();
                try { release.await(); }
                catch (InterruptedException e) { interrupted.countDown(); release.await(); }
                return "finished";
            });
            try {
                assertTrue(entered.await(3, TimeUnit.SECONDS));
                assertTrue(task.cancel(true));
                assertTrue(interrupted.await(3, TimeUnit.SECONDS));
                assertFalse(task.isRunning());
                assertTrue(task.isExecuting());
            } finally { release.countDown(); }
        }
    }

    @ParameterizedTest @EnumSource(ApplicationApiEndToEndTest.Api.class)
    void sharingProviderWorkBetweenRequestsPropagatesOwnerCancellation(
            ApplicationApiEndToEndTest.Api api) throws Exception {
        for (ApplicationApiEndToEndTest.Join join : List.of(
                ApplicationApiEndToEndTest.Join.ALL,
                ApplicationApiEndToEndTest.Join.ANY,
                ApplicationApiEndToEndTest.Join.RACE)) {
            try (ApplicationApiEndToEndTest.Checkout checkout = new ApplicationApiEndToEndTest.Checkout(api);
                 ApplicationApiEndToEndTest.Backend provider = new ApplicationApiEndToEndTest.Backend("provider");
                 ExecutorService requests = Executors.newVirtualThreadPerTaskExecutor()) {
                Async<String> sharedQuote = checkout.fetch("shared-quote", provider);
                try {
                    provider.started();
                    CountDownLatch secondRequestStarted = new CountDownLatch(1);
                    Future<String> secondRequest = requests.submit(() -> {
                        secondRequestStarted.countDown();
                        try { return sharedQuote.await(); }
                        catch (CancellationException e) { return "quote unavailable"; }
                    });
                    assertTrue(secondRequestStarted.await(3, TimeUnit.SECONDS));
                    Async<String> cache = checkout.fetch("cache", () -> {
                        if (join == ApplicationApiEndToEndTest.Join.ALL) throw new IllegalStateException("checkout rejected");
                        return "cached quote";
                    });
                    if (join == ApplicationApiEndToEndTest.Join.ALL) {
                        assertThrows(IllegalStateException.class, () -> checkout.collect(join, List.of(sharedQuote, cache)));
                    } else {
                        assertEquals("cached quote", checkout.collect(join, List.of(sharedQuote, cache)));
                    }
                    assertEquals("quote unavailable", secondRequest.get(3, TimeUnit.SECONDS));
                    provider.stopped();
                    assertTrue(sharedQuote.isCancelled());
                    assertTrue(provider.interrupted.get());
                } finally { provider.release.countDown(); }
            }
        }
    }

    @ParameterizedTest @EnumSource(Outcome.class)
    void auditCallbacksUsePublisherBeforeCompletionAndCallerAfterCompletion(Outcome outcome) throws Exception {
        CountDownLatch releaseOperation = new CountDownLatch(1);
        AtomicReference<Thread> worker = new AtomicReference<>();
        AtomicReference<Thread> earlyAudit = new AtomicReference<>();
        AtomicReference<Thread> lateAudit = new AtomicReference<>();
        try (AsyncRuntime runtime = AsyncRuntime.builder().build()) {
            Async<String> task = runtime.createUnstartedTask("audit-order", () -> {
                worker.set(Thread.currentThread());
                waitFor(releaseOperation);
                if (outcome == Outcome.FAILURE) throw new IllegalStateException("declined");
                return "paid";
            });
            task.onComplete(() -> earlyAudit.set(Thread.currentThread()));
            try {
                if (outcome == Outcome.CANCELLED) {
                    task.cancel();
                    assertThrows(CancellationException.class, task::await);
                    assertSame(Thread.currentThread(), earlyAudit.get());
                } else {
                    task.start();
                    releaseOperation.countDown();
                    if (outcome == Outcome.FAILURE) assertThrows(IllegalStateException.class, task::await);
                    else assertEquals("paid", task.await());
                    assertNotNull(worker.get());
                    assertSame(worker.get(), earlyAudit.get());
                    assertNotSame(Thread.currentThread(), earlyAudit.get());
                }
                task.onComplete(() -> lateAudit.set(Thread.currentThread()));
                assertSame(Thread.currentThread(), lateAudit.get());
            } finally { releaseOperation.countDown(); }
        }
    }

    @Test
    void configuredCheckoutHandlesDeclineWithoutEscapingScopeOrCallingInfrastructureHandler() {
        ThreadLocal<String> tenant = new ThreadLocal<>();
        AtomicReference<Throwable> uncaught = new AtomicReference<>();
        AtomicReference<AsyncScope> completedScope = new AtomicReference<>();
        try (AsyncRuntime runtime = AsyncRuntime.builder()
                .taskDecorator(work -> {
                    String captured = tenant.get();
                    return () -> {
                        tenant.set(captured);
                        try { work.run(); } finally { tenant.remove(); }
                    };
                })
                .uncaughtExceptionHandler((thread, failure) -> uncaught.set(failure)).build()) {
            tenant.set("customer-A");
            String response = runtime.scoped(scope -> {
                completedScope.set(scope);
                Async<String> payment = scope.start(() -> {
                    assertEquals("customer-A", tenant.get());
                    throw new IOException("card declined");
                });
                try { return payment.await(); }
                catch (AsyncExecutionException e) {
                    assertEquals("card declined", e.getCause().getMessage());
                    return "payment required";
                }
            });
            assertEquals("payment required", response);
            assertTrue(completedScope.get().isClosed());
            assertNull(uncaught.get());
            assertEquals("customer-A", tenant.get());
        } finally { tenant.remove(); }
    }

    @Test
    void batchEndpointRendersMixedOutcomesAndRetainsSnapshotsAfterInputChanges() {
        try (AsyncRuntime runtime = AsyncRuntime.builder().build()) {
            List<AsyncOutcome<String>> outcomes = runtime.scoped(scope -> {
                Async<String> delivered = scope.start(() -> "receipt-42");
                Async<String> failed = scope.start(() -> { throw new IOException("mailbox offline"); });
                Async<String> cancelled = scope.start(() -> { new CountDownLatch(1).await(); return "late"; });
                cancelled.cancel();
                ArrayList<Async<String>> submissions = new ArrayList<>(
                        List.of(delivered, failed, cancelled));
                var handles = scope.allSettled(submissions);
                List<AsyncOutcome<String>> results = scope.settledResults(submissions);
                submissions.clear();
                assertEquals(3, handles.size());
                assertThrows(UnsupportedOperationException.class, handles::clear);
                return results;
            });
            List<String> response = outcomes.stream().map(outcome -> switch (outcome) {
                case AsyncOutcome.Success<String> success -> "sent:" + success.value();
                case AsyncOutcome.Failure<String> failure -> "retry:" + failure.cause().getMessage();
                case AsyncOutcome.Cancelled<String> ignored -> "cancelled";
            }).toList();
            assertEquals(List.of("sent:receipt-42", "retry:mailbox offline", "cancelled"), response);
            assertThrows(UnsupportedOperationException.class, outcomes::clear);
        }
    }

}
