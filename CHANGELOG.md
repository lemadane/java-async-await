# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Changed
- `allSettled` returns an immutable snapshot of task handles instead of the caller's collection.
- Documented callback execution threads, combinator cancellation ownership, and uncaught-handler limitations.
- **API Renamed**: `AsyncTask` → `Async`, `AsyncTaskScope` → `AsyncScope`, `AsyncTaskDecorator` → `AsyncDecorator`, `AsyncTaskExecutionException` → `AsyncExecutionException`.
- **Security**: `SecurityAsyncTaskDecorator` now gives each task its own `SecurityContext` copy instead of sharing one mutable instance across concurrent tasks.
- **Security**: Request attribute propagation is now opt-in via `vt.concurrent.propagate-request-context=true` (was on by default), because tasks that outlive the HTTP request may access recycled request objects.
- The default uncaught exception handler and completion-listener failures are now logged via `System.Logger` instead of being silently swallowed.

### Added
- `AsyncRuntime.scoped(...)` uses the configured runtime for automatic scope cleanup.
- `Async.isExecuting()` distinguishes physical execution from logical cancellation.
- `AsyncOutcome` and `settledResults(...)` provide immutable terminal outcome snapshots on all facades.
- `AsyncRuntime.createUnstartedTask(String, Runnable)` overload.

### Fixed
- Timed awaits apply one deadline to result and completion-listener waits; awaiters no longer dispatch callbacks.
- Untimed awaits wait for pre-publication listeners consistently for success, failure, and cancellation.
- Scopes retain unfinished runners without rethrowing failures already consumed through their await/combinator APIs.
- Combinators accept `Collection<? extends Async<? extends T>>`, including ordinary typed task lists.
- `all`/`any`/`race`/`allSettled` now cancel all participating tasks when the awaiting thread is interrupted, instead of orphaning them.
- `Async.start()` no longer leaves the task stuck in `RUNNING` when submission fails; the task transitions to `FAILED` and awaiters unblock.
- `Async.start()` no longer holds the state lock while submitting to the executor.
- `AsyncScope.close()` now joins the physical runner threads of cancelled children, and concurrent `close()` callers wait for the first close to complete.
- `AsyncRuntime.close()` cancels in-flight tasks (including executor-queued tasks discarded by `shutdownNow()`), so their awaiters unblock.
- `await()` now returns only after registered `onComplete` listeners have run.
- `lifecycleState()`/`state()` no longer transiently contradict the underlying future's terminal state.
- Combinators validate null collections and null elements consistently.

## [0.1.0-beta.1] - 2026-07-28

### Added
- **AsyncTask Lifecycle State Machine**: Added a controlled internal state machine inside `AsyncTask` (`CREATED`, `RUNNING`, `SUCCESS`, `FAILED`, `CANCELLED`) to ensure robust execution and prevention of duplicate starts.
- **AsyncTaskInterruptedException**: Introduced a dedicated unchecked exception thrown when the awaiting thread itself is interrupted.
- **awaitAndCancel helper**: Introduced `awaitAndCancel(task, timeout)` method to support explicitly cancelling a task when its await times out.
- **Default Spring Context Propagation**: Autoconfigured default context decorators for MDC, Spring Security, request context, and locales, composed in a deterministic order.
- **AsyncTaskScope Leak Prevention**: Finished tasks are now removed from internal tracking as soon as they complete and are awaited, preventing memory growth.
- **Multi-Module Publishing**: Centrally configured Maven Central compatible publishing with signing, sources/javadocs jars, POM metadata, and local publishing support (`publishToMavenLocal`).
- **POM validation**: Added a Gradle task `validatePom` to verify that generated POM files contain all required metadata.
- **Stress Testing**: Added a Gradle task `stressTest` running JUnit 5 tests tagged with `stress` to verify concurrency correctness under high-load scenarios.
- **JMH Benchmarks**: Added a new `benchmarks` module using JMH to compare direct virtual threads vs library primitives.

### Fixed
- **AsyncTask Lifecycle Consistency**: Redesigned the task completion mechanism so the underlying `ManagedFutureTask` serves as the single authoritative completion source of truth, preventing custom AsyncTask state from diverging.
- **Exactly-Once Completion Listeners**: Ensured completion listeners are triggered exactly once without holding any internal task-state locks, eliminating duplicate execution races.
- **Decorator Setup/Cleanup Failure Semantics**: Ensured that decorator setup and cleanup failures transition the task to `FAILED` and properly propagate the exceptions (including suppressing cleanup errors when the user operation also fails).
- **AsyncTaskScope Race Condition**: Resolved the race condition between task submission and scope closing by synchronizing state checking and task registration under a `ReentrantLock`.
- **AsyncTaskScope Deadlock**: Prevented deadlocks when a scope's child task itself calls `scope.close()` by bypassing the `await()` call for the current thread.
- **Interruption flag leak**: Fixed child task interruption incorrectly setting the interrupt flag of the awaiting thread.
- **Spring dependency bloat**: Fixed hardcoded Spring Boot version runtime constraint by using `compileOnly` scope, enabling consumer applications to manage their own Spring Boot version.
- **Combinator Safety**: Prevented combinators from hanging after decorator-level failures.
- **AsyncTaskScope AsyncTask Ownership**: Changed task ownership validation to match immutable task scope IDs rather than set containment. This resolves incorrect `IllegalArgumentException` on repeated `await()` calls of completed and cleaned tasks.
