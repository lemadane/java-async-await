package example.e2e;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import vt.async.await.*;

import java.io.IOException;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Consumer workflows: no reflection, mocks, or access to library internals. */
@Tag("e2e")
@Timeout(15)
class ApplicationApiEndToEndTest {
    enum Api { STATIC, RUNTIME, SCOPE }
    enum Join { ALL, ANY, RACE, SETTLED }
    enum Outcome { SUCCESS, FAILURE, CANCELLED }
    static final Duration BUDGET = Duration.ofSeconds(3);

    static Stream<org.junit.jupiter.params.provider.Arguments> joins() {
        return Arrays.stream(Api.values()).flatMap(api -> Arrays.stream(Join.values())
                .map(join -> org.junit.jupiter.params.provider.Arguments.of(api, join)));
    }

    static Stream<org.junit.jupiter.params.provider.Arguments> outcomes() {
        return joins().flatMap(args -> Arrays.stream(Outcome.values()).map(outcome ->
                org.junit.jupiter.params.provider.Arguments.of(args.get()[0], args.get()[1], outcome)));
    }

    /** Application boundary allowing the same checkout contract to run through every facade. */
    static final class Checkout implements AutoCloseable {
        final Api api;
        final AsyncRuntime runtime = AsyncRuntime.builder().threadNamePrefix("checkout-").build();
        final AsyncScope scope;
        final List<Async<?>> requests = new ArrayList<>();
        Checkout(Api api) {
            this.api = api;
            scope = api == Api.SCOPE ? runtime.scope() : null;
        }
        Async<String> fetch(String name, Callable<String> backend) {
            Async<String> task = switch (api) {
                case STATIC -> VT.async(name, backend);
                case RUNTIME -> runtime.async(name, backend);
                case SCOPE -> scope.async(name, backend);
            };
            requests.add(task);
            return task;
        }
        String await(Async<String> task) {
            return switch (api) {
                case STATIC -> VT.await(task);
                case RUNTIME -> runtime.await(task);
                case SCOPE -> scope.await(task);
            };
        }
        String await(Async<String> task, Duration timeout, boolean cancel) {
            return switch (api) {
                case STATIC -> cancel ? VT.awaitAndCancel(task, timeout) : VT.await(task, timeout);
                case RUNTIME -> cancel ? runtime.awaitAndCancel(task, timeout) : runtime.await(task, timeout);
                case SCOPE -> cancel ? scope.awaitAndCancel(task, timeout) : scope.await(task, timeout);
            };
        }
        Object collect(Join join, Collection<Async<? extends String>> tasks) {
            return switch (api) {
                case STATIC -> switch (join) {
                    case ALL -> VT.all(tasks); case ANY -> VT.any(tasks);
                    case RACE -> VT.race(tasks); case SETTLED -> VT.allSettled(tasks);
                };
                case RUNTIME -> switch (join) {
                    case ALL -> runtime.all(tasks); case ANY -> runtime.any(tasks);
                    case RACE -> runtime.race(tasks); case SETTLED -> runtime.allSettled(tasks);
                };
                case SCOPE -> switch (join) {
                    case ALL -> scope.all(tasks); case ANY -> scope.any(tasks);
                    case RACE -> scope.race(tasks); case SETTLED -> scope.allSettled(tasks);
                };
            };
        }
        @Override public void close() {
            requests.forEach(Async::cancel);
            try {
                if (scope != null) {
                    // A scope may rethrow an already-observed backend failure during cleanup.
                    try { scope.close(); }
                    catch (RuntimeException | Error e) {
                        assertTrue(requests.stream().anyMatch(task -> task.state() == Future.State.FAILED
                                        && (task.exceptionNow() == e || task.exceptionNow() == e.getCause())),
                                "Unexpected scope cleanup failure: " + e);
                    }
                    assertTrue(scope.isClosed());
                }
            } finally { runtime.close(); }
        }
    }

    /** A controllable downstream service, including a real interruption/cleanup path. */
    static final class Backend implements Callable<String>, AutoCloseable {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final CountDownLatch exited = new CountDownLatch(1);
        final AtomicBoolean interrupted = new AtomicBoolean();
        final String value;
        Backend(String value) { this.value = value; }
        @Override public String call() throws Exception {
            entered.countDown();
            try { release.await(); return value; }
            catch (InterruptedException e) { interrupted.set(true); throw e; }
            finally { exited.countDown(); }
        }
        void started() throws InterruptedException { assertTrue(entered.await(3, TimeUnit.SECONDS)); }
        void stopped() throws InterruptedException { assertTrue(exited.await(3, TimeUnit.SECONDS)); }
        @Override public void close() { release.countDown(); }
    }

    @ParameterizedTest @EnumSource(Api.class)
    void checkoutLoadsIndependentBackendsConcurrently(Api api) throws Exception {
        try (Checkout app = new Checkout(api); Backend stock = new Backend("stock"); Backend price = new Backend("price")) {
            Async<String> a = app.fetch("stock", stock);
            Async<String> b = app.fetch("price", price);
            stock.started(); price.started(); // Both must start before either is released.
            assertEquals("stock", a.name());
            assertTrue(a.isRunning()); assertTrue(a.isVirtualThread());
            assertEquals(Async.State.RUNNING, a.lifecycleState());
            assertEquals(Future.State.RUNNING, a.state());
            assertFalse(a.isDone());
            AtomicInteger audited = new AtomicInteger();
            a.onComplete(audited::incrementAndGet);
            stock.release.countDown(); price.release.countDown();
            assertEquals(List.of("stock", "price"), app.collect(Join.ALL, List.of(a, b)));
            assertEquals("stock", app.await(a));
            assertEquals("price", app.await(b, BUDGET, false));
            assertEquals("price", app.await(b, BUDGET, true));
            assertEquals(1, audited.get());
            a.onComplete(audited::incrementAndGet);
            assertEquals(2, audited.get());
            assertEquals(Async.State.SUCCESS, a.lifecycleState());
            assertEquals(Future.State.SUCCESS, a.state());
            assertTrue(a.isDone()); assertFalse(a.isCancelled()); assertFalse(a.isRunning());
            assertFalse(a.cancel());
        }
    }

    @ParameterizedTest @MethodSource("outcomes")
    void aggregationHandlesEveryTerminalOutcome(Api api, Join join, Outcome outcome) throws Exception {
        try (Checkout app = new Checkout(api)) {
            IllegalStateException outage = new IllegalStateException("inventory unavailable");
            Async<String> task = app.fetch("inventory", () -> {
                if (outcome == Outcome.FAILURE) throw outage;
                if (outcome == Outcome.CANCELLED) new CountDownLatch(1).await();
                return "reserved";
            });
            if (outcome == Outcome.CANCELLED) task.cancel();
            Collection<Async<? extends String>> tasks = List.of(task);
            if (join == Join.SETTLED) {
                assertSame(tasks, app.collect(join, tasks));
                assertTrue(task.isDone());
                assertEquals(switch (outcome) {
                    case SUCCESS -> Future.State.SUCCESS;
                    case FAILURE -> Future.State.FAILED;
                    case CANCELLED -> Future.State.CANCELLED;
                }, task.state());
            } else if (outcome == Outcome.SUCCESS) {
                assertEquals(join == Join.ALL ? List.of("reserved") : "reserved", app.collect(join, tasks));
            } else if (join == Join.ANY) {
                AggregateException failure = assertThrows(AggregateException.class, () -> app.collect(join, tasks));
                assertEquals(1, failure.getCauses().size());
                if (outcome == Outcome.FAILURE) assertSame(outage, failure.getCauses().get(0));
                else assertInstanceOf(CancellationException.class, failure.getCauses().get(0));
            } else if (outcome == Outcome.FAILURE) {
                assertSame(outage, assertThrows(IllegalStateException.class, () -> app.collect(join, tasks)));
            } else {
                assertThrows(CancellationException.class, () -> app.collect(join, tasks));
            }
        }
    }

    @ParameterizedTest @EnumSource(Api.class)
    void failFastCheckoutCancelsSiblingAndFallbackCancelsUnusedProvider(Api api) throws Exception {
        try (Checkout app = new Checkout(api); Backend slow = new Backend("slow")) {
            Async<String> pending = app.fetch("slow", slow);
            slow.started();
            Async<String> failed = app.fetch("failed", () -> { throw new IOException("offline"); });
            AsyncExecutionException error = assertThrows(AsyncExecutionException.class,
                    () -> app.collect(Join.ALL, List.of(pending, failed)));
            assertInstanceOf(IOException.class, error.getCause());
            slow.stopped();
            assertTrue(pending.isCancelled()); assertTrue(slow.interrupted.get());
        }
        for (Join join : List.of(Join.ANY, Join.RACE)) {
            try (Checkout app = new Checkout(api); Backend slow = new Backend("slow")) {
                Async<String> pending = app.fetch("slow", slow);
                slow.started();
                Async<String> winner = app.fetch("cache", () -> "cached quote");
                assertEquals("cached quote", app.collect(join, List.of(winner, pending)));
                slow.stopped();
                assertTrue(pending.isCancelled());
            }
        }
        try (Checkout app = new Checkout(api)) {
            Async<String> failed = app.fetch("primary", () -> { throw new IOException("offline"); });
            Async<String> fallback = app.fetch("backup", () -> "backup quote");
            assertEquals("backup quote", app.collect(Join.ANY, List.of(failed, fallback)));
        }
    }

    @ParameterizedTest @EnumSource(Api.class)
    void requestBudgetCanLeaveWorkRunningOrCancelIt(Api api) throws Exception {
        for (boolean cancel : List.of(false, true)) {
            try (Checkout app = new Checkout(api); Backend backend = new Backend("receipt")) {
                Async<String> task = app.fetch("payment", backend);
                backend.started();
                AsyncTimeoutException failure = assertThrows(AsyncTimeoutException.class,
                        () -> app.await(task, Duration.ZERO, cancel));
                assertEquals("payment", failure.taskName());
                assertEquals(Duration.ZERO, failure.timeout());
                assertInstanceOf(TimeoutException.class, failure.getCause());
                assertEquals(cancel, task.isCancelled());
                if (!cancel) {
                    backend.release.countDown();
                    assertEquals("receipt", app.await(task));
                } else {
                    backend.stopped();
                    assertTrue(backend.interrupted.get());
                }
            }
        }
    }

    @ParameterizedTest @MethodSource("joins")
    void abandonedRequestInterruptsAllParticipatingBackends(Api api, Join join) throws Exception {
        try (Checkout app = new Checkout(api); Backend backend = new Backend("late")) {
            Async<String> task = app.fetch("request", backend);
            backend.started();
            CompletableFuture<Boolean> result = new CompletableFuture<>();
            Thread request = Thread.ofVirtual().start(() -> {
                try {
                    Thread.currentThread().interrupt();
                    app.collect(join, List.of(task));
                    result.complete(false);
                } catch (AsyncInterruptedException expected) {
                    result.complete(Thread.currentThread().isInterrupted()
                            && expected.getCause() instanceof InterruptedException);
                } catch (Throwable error) { result.completeExceptionally(error); }
            });
            try {
                assertTrue(result.get(3, TimeUnit.SECONDS));
                backend.stopped();
                assertTrue(task.isCancelled());
                assertTrue(backend.interrupted.get());
            } finally { request.interrupt(); request.join(3000); }
        }
    }

    @ParameterizedTest @MethodSource("joins")
    void invalidAggregationInputsFailAtApplicationBoundary(Api api, Join join) {
        try (Checkout app = new Checkout(api)) {
            assertThrows(IllegalArgumentException.class, () -> app.collect(join, null));
            assertThrows(NullPointerException.class, () -> app.collect(join, Arrays.asList((Async<String>) null)));
            if (join == Join.ALL || join == Join.SETTLED) {
                assertEquals(List.of(), app.collect(join, List.of()));
            } else assertThrows(IllegalArgumentException.class, () -> app.collect(join, List.of()));
        }
    }

    @ParameterizedTest @EnumSource(Api.class)
    void applicationReceivesNullResultsAndOriginalFailures(Api api) throws Exception {
        try (Checkout app = new Checkout(api)) {
            assertNull(app.await(app.fetch("optional-discount", () -> null)));
            IllegalArgumentException invalid = new IllegalArgumentException("invalid order");
            IOException offline = new IOException("offline");
            AssertionError fatal = new AssertionError("backend invariant");
            for (Throwable cause : List.of(invalid, offline, fatal)) {
                Async<String> task = app.fetch("failing-backend", () -> {
                    if (cause instanceof Error error) throw error;
                    throw (Exception) cause;
                });
                Throwable actual = assertThrows(Throwable.class, () -> app.await(task));
                if (cause == offline) assertSame(cause, assertInstanceOf(AsyncExecutionException.class, actual).getCause());
                else assertSame(cause, actual);
                Throwable timed = assertThrows(Throwable.class, () -> app.await(task, BUDGET, false));
                if (cause == offline) assertSame(cause, timed.getCause());
                else assertSame(cause, timed);
            }
        }
    }

    @ParameterizedTest @EnumSource(Api.class)
    void interruptedSingleAwaitPreservesWorkUntilApplicationCancelsIt(Api api) throws Exception {
        for (boolean timed : List.of(false, true)) {
            try (Checkout app = new Checkout(api); Backend backend = new Backend("late")) {
                Async<String> task = app.fetch("order", backend);
                backend.started();
                CompletableFuture<Boolean> result = new CompletableFuture<>();
                Thread waiter = Thread.ofVirtual().start(() -> {
                    try {
                        Thread.currentThread().interrupt();
                        if (timed) app.await(task, BUDGET, false); else app.await(task);
                        result.complete(false);
                    } catch (AsyncInterruptedException expected) {
                        result.complete(Thread.currentThread().isInterrupted());
                    } catch (Throwable failure) { result.completeExceptionally(failure); }
                });
                try {
                    assertTrue(result.get(3, TimeUnit.SECONDS));
                    assertFalse(task.isCancelled());
                    assertTrue(task.cancel(true));
                    backend.stopped();
                    assertTrue(backend.interrupted.get());
                } finally { waiter.interrupt(); waiter.join(3000); }
            }
        }
    }

    @ParameterizedTest @EnumSource(Api.class)
    void batchAuditRetainsMixedOutcomesAndFallbackReportsAllFailures(Api api) throws Exception {
        try (Checkout app = new Checkout(api)) {
            Async<String> ok = app.fetch("audit-ok", () -> "recorded");
            IllegalStateException first = new IllegalStateException("sink one unavailable");
            IllegalArgumentException second = new IllegalArgumentException("sink two unavailable");
            Async<String> failed = app.fetch("audit-failed", () -> { throw first; });
            Async<String> cancelled = app.fetch("audit-cancelled", () -> {
                new CountDownLatch(1).await(); return "unexpected";
            });
            cancelled.cancel();
            Collection<Async<? extends String>> batch = List.of(ok, failed, cancelled);
            assertSame(batch, app.collect(Join.SETTLED, batch));
            assertEquals("recorded", ok.resultNow());
            assertSame(first, failed.exceptionNow());
            assertTrue(cancelled.isCancelled());
            Async<String> another = app.fetch("backup-failed", () -> { throw second; });
            AggregateException aggregate = assertThrows(AggregateException.class,
                    () -> app.collect(Join.ANY, List.of(failed, another)));
            assertEquals(Set.of(first, second), new HashSet<>(aggregate.getCauses()));
            assertThrows(UnsupportedOperationException.class, () -> aggregate.getCauses().clear());
        }
    }

    @Test
    void everySubmissionOverloadExecutesApplicationWork() {
        AtomicInteger audit = new AtomicInteger();
        Runnable record = audit::incrementAndGet;
        try (AsyncRuntime runtime = AsyncRuntime.builder().build(); AsyncScope scope = VT.scope()) {
            assertEquals("static", VT.await(VT.async(() -> "static")));
            assertEquals("runtime", runtime.await(runtime.async(() -> "runtime")));
            assertEquals("scope", scope.await(scope.async(() -> "scope")));
            assertNull(VT.await(VT.async(record)));
            assertNull(VT.await(VT.async("audit", record)));
            assertNull(runtime.await(runtime.async(record)));
            assertNull(runtime.await(runtime.async("audit", record)));
            assertNull(scope.await(scope.async(record)));
            assertNull(scope.await(scope.async("audit", record)));
            assertEquals(6, audit.get());
        }
    }

    @Test
    void lazyJobsSupportFutureClientsAndCancellationBeforeDispatch() throws Exception {
        try (AsyncRuntime runtime = AsyncRuntime.builder().build(); Backend backend = new Backend("export.csv")) {
            Async<String> job = runtime.createUnstartedTask("export", backend);
            assertEquals(Async.State.CREATED, job.lifecycleState());
            assertFalse(job.isRunning()); assertFalse(job.isDone());
            assertThrows(IllegalStateException.class, job::resultNow);
            job.start(); job.start();
            backend.started();
            assertThrows(TimeoutException.class, () -> job.get(0, TimeUnit.NANOSECONDS));
            assertThrows(AsyncTimeoutException.class, () -> job.await(Duration.ZERO));
            assertThrows(IllegalArgumentException.class, () -> job.await(Duration.ofNanos(-1)));
            assertThrows(NullPointerException.class, () -> job.await(null));
            backend.release.countDown();
            assertEquals("export.csv", job.get());
            assertEquals("export.csv", job.get(3, TimeUnit.SECONDS));
            assertEquals("export.csv", job.await(BUDGET));
            assertEquals("export.csv", job.resultNow());
            assertThrows(IllegalStateException.class, job::exceptionNow);
            AtomicInteger deliveries = new AtomicInteger();
            Async<Void> email = runtime.createUnstartedTask("email", (Runnable) deliveries::incrementAndGet);
            email.start(); assertNull(email.await());
            Async<Void> cancelled = runtime.createUnstartedTask("cancelled-email", (Runnable) deliveries::incrementAndGet);
            assertTrue(cancelled.cancel(false)); cancelled.start();
            assertThrows(CancellationException.class, cancelled::get);
            assertFalse(cancelled.cancel(true));
            assertEquals(1, deliveries.get());
            IOException unavailable = new IOException("storage unavailable");
            Async<String> failed = runtime.async(() -> { throw unavailable; });
            assertSame(unavailable, assertThrows(ExecutionException.class, failed::get).getCause());
            assertSame(unavailable, failed.exceptionNow());
            assertThrows(IllegalStateException.class, failed::resultNow);
        }
    }

    @Test
    void requestScopeAlwaysCleansChildrenOnApplicationFailure() throws Exception {
        for (boolean checked : List.of(false, true)) {
            try (Backend backend = new Backend("unused")) {
                Exception failure = checked ? new IOException("checkout failed") : new IllegalArgumentException("bad order");
                RuntimeException actual = assertThrows(RuntimeException.class, () -> VT.scoped(scope -> {
                    scope.async("reserve", backend);
                    backend.started();
                    throw failure;
                }));
                if (checked) assertSame(failure, assertInstanceOf(AsyncExecutionException.class, actual).getCause());
                else assertSame(failure, actual);
                backend.stopped(); assertTrue(backend.interrupted.get());
            }
        }
        assertEquals("receipt", VT.scoped(scope -> scope.await(scope.async(() -> "receipt"))));
        try (AsyncScope first = VT.scope(); AsyncScope second = VT.scope()) {
            Async<String> foreign = first.async(() -> "foreign");
            assertThrows(IllegalArgumentException.class, () -> second.await(foreign));
            assertThrows(IllegalArgumentException.class, () -> second.all(List.of(foreign)));
            assertEquals("foreign", first.await(foreign));
        }
        AsyncScope scope = VT.scope();
        try (Backend backend = new Backend("unused")) {
            Async<String> task = scope.async(backend);
            backend.started(); scope.cancel(); scope.close(); scope.close();
            backend.stopped(); assertTrue(task.isCancelled()); assertTrue(scope.isClosed());
            assertThrows(IllegalStateException.class, () -> scope.async(() -> "late"));
        } finally { scope.close(); }
    }

    @Test
    void requestScopeWaitsForCancelledBackendCleanupAcrossConcurrentClosers() throws Exception {
        AsyncScope scope = VT.scope();
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch cleanupStarted = new CountDownLatch(1);
        CountDownLatch allowCleanup = new CountDownLatch(1);
        AtomicBoolean resourceClosed = new AtomicBoolean();
        Async<String> reservation = scope.async("reservation", () -> {
            entered.countDown();
            try {
                new CountDownLatch(1).await();
                return "unexpected";
            } finally {
                cleanupStarted.countDown();
                boolean released = false;
                while (!released) {
                    try { allowCleanup.await(); released = true; }
                    catch (InterruptedException ignored) { /* Finish releasing the reservation. */ }
                }
                resourceClosed.set(true);
            }
        });
        try (ExecutorService requests = Executors.newVirtualThreadPerTaskExecutor()) {
            try {
                assertTrue(entered.await(3, TimeUnit.SECONDS));
                assertThrows(AsyncTimeoutException.class,
                        () -> scope.awaitAndCancel(reservation, Duration.ZERO));
                assertTrue(cleanupStarted.await(3, TimeUnit.SECONDS));
                Future<?> firstClose = requests.submit(scope::close);
                Future<?> secondClose = requests.submit(scope::close);
                assertThrows(TimeoutException.class, () -> firstClose.get(100, TimeUnit.MILLISECONDS));
                assertThrows(TimeoutException.class, () -> secondClose.get(100, TimeUnit.MILLISECONDS));
                assertFalse(scope.isClosed());
                assertFalse(resourceClosed.get());
                allowCleanup.countDown();
                firstClose.get(3, TimeUnit.SECONDS);
                secondClose.get(3, TimeUnit.SECONDS);
                assertTrue(scope.isClosed());
                assertTrue(resourceClosed.get());
                assertTrue(reservation.isCancelled());
            } finally { allowCleanup.countDown(); }
        } finally { scope.close(); }
    }

    @Test
    void cancellingWithoutInterruptionLetsBackgroundSideEffectFinish() throws Exception {
        try (AsyncRuntime runtime = AsyncRuntime.builder().build(); Backend backend = new Backend("written")) {
            Async<String> write = runtime.async("audit-write", backend);
            backend.started();
            assertTrue(write.cancel(false));
            assertThrows(CancellationException.class, write::await);
            assertFalse(backend.interrupted.get());
            backend.release.countDown(); backend.stopped();
            assertFalse(backend.interrupted.get());
            assertEquals(Future.State.CANCELLED, write.state());
        }
    }

    @Test
    void brokenCompletionObserverDoesNotLoseTheBusinessResultOrOtherObservers() {
        try (AsyncRuntime runtime = AsyncRuntime.builder().build()) {
            Async<String> task = runtime.createUnstartedTask("receipt", () -> "paid");
            AtomicInteger delivered = new AtomicInteger();
            AtomicReference<String> observed = new AtomicReference<>();
            task.onComplete(() -> { throw new IllegalStateException("metrics unavailable"); });
            task.onComplete(() -> {
                observed.set(task.await());
                delivered.incrementAndGet();
            });
            task.start();
            assertEquals("paid", task.await());
            assertEquals("paid", observed.get());
            assertEquals(1, delivered.get());
            task.onComplete(delivered::incrementAndGet);
            assertEquals(2, delivered.get());
            assertThrows(NullPointerException.class, () -> task.onComplete(null));
        }
    }

    @Test
    void applicationShutdownCancelsQueuedRequestsAndHonorsExecutorOwnership() throws Exception {
        for (boolean owned : List.of(false, true)) {
            try (ExecutorService executor = Executors.newSingleThreadExecutor(); Backend backend = new Backend("late")) {
                AsyncRuntime runtime = AsyncRuntime.builder().executorService(executor, owned).build();
                try {
                    Async<String> running = runtime.async("running", backend);
                    backend.started();
                    Async<String> queued = runtime.async("queued", () -> "should not run");
                    Async<String> deferred = runtime.createUnstartedTask("deferred", () -> "should not run");
                    runtime.close(); runtime.close();
                    backend.stopped();
                    assertTrue(runtime.isShutdown());
                    assertTrue(running.isCancelled()); assertTrue(queued.isCancelled());
                    assertThrows(CancellationException.class, queued::await);
                    assertThrows(IllegalStateException.class, deferred::start);
                    assertThrows(IllegalStateException.class, () -> runtime.async(() -> "late"));
                    assertEquals(owned, executor.isShutdown());
                    if (!owned) assertEquals("usable", executor.submit(() -> "usable").get(3, TimeUnit.SECONDS));
                } finally { runtime.close(); }
            }
        }
    }

    @Test
    void rejectedBackgroundJobFailsAndNotifiesApplication() {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try (AsyncRuntime runtime = AsyncRuntime.builder().executorService(executor, false).build()) {
            Async<String> task = runtime.createUnstartedTask("report", () -> "report");
            AtomicInteger notified = new AtomicInteger();
            task.onComplete(notified::incrementAndGet);
            executor.shutdownNow();
            assertThrows(RejectedExecutionException.class, task::start);
            assertThrows(RejectedExecutionException.class, task::await);
            assertEquals(1, notified.get());
            assertEquals(Async.State.FAILED, task.lifecycleState());
        } finally { executor.shutdownNow(); }
    }

    @Test
    void tracingDecoratorsRestoreContextAndPreserveBusinessAndCleanupFailures() {
        ThreadLocal<String> tenant = new ThreadLocal<>();
        List<String> events = new CopyOnWriteArrayList<>();
        AsyncDecorator tracing = operation -> {
            String captured = tenant.get();
            return () -> {
                tenant.set(captured); events.add("enter");
                try { operation.run(); } finally { tenant.remove(); events.add("exit"); }
            };
        };
        AsyncDecorator audit = operation -> () -> { events.add("audit"); operation.run(); };
        AtomicReference<Throwable> uncaught = new AtomicReference<>();
        try (AsyncRuntime runtime = AsyncRuntime.builder().threadNamePrefix("tenant-")
                .taskDecorator(tracing.andThen(audit).andThen(AsyncDecorator.identity()))
                .uncaughtExceptionHandler((thread, failure) -> uncaught.set(failure)).build()) {
            tenant.set("customer-A");
            Async<String> task = runtime.async("invoice", () -> {
                assertTrue(Thread.currentThread().getName().startsWith("tenant-invoice-"));
                return tenant.get();
            });
            assertEquals("customer-A", task.await());
            assertEquals(List.of("enter", "audit", "exit"), events);
            assertEquals("customer-A", tenant.get());
            assertNull(uncaught.get());
        } finally { tenant.remove(); }
        IOException business = new IOException("payment failed");
        IllegalStateException cleanup = new IllegalStateException("audit failed");
        Runnable failCleanup = () -> { throw cleanup; };
        for (boolean failBusiness : List.of(false, true)) {
            try (AsyncRuntime runtime = AsyncRuntime.builder().taskDecorator(operation -> () -> {
                try { operation.run(); } finally { failCleanup.run(); }
            }).build()) {
                Async<String> task = runtime.async(() -> { if (failBusiness) throw business; return "ok"; });
                if (failBusiness) {
                    assertSame(business, assertThrows(AsyncExecutionException.class, task::await).getCause());
                    assertArrayEquals(new Throwable[]{cleanup}, business.getSuppressed());
                } else assertSame(cleanup, assertThrows(IllegalStateException.class, task::await));
            }
        }
        try (AsyncRuntime runtime = AsyncRuntime.builder().taskDecorator(operation -> () -> { throw cleanup; }).build()) {
            AtomicBoolean ran = new AtomicBoolean();
            Async<Void> task = runtime.async(() -> { ran.set(true); });
            assertSame(cleanup, assertThrows(IllegalStateException.class, task::await));
            assertFalse(ran.get());
        }
    }
}
