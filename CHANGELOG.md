# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [0.3.0] - Unreleased

### Changed
- Rebranded as **Java Concur — Modern Concurrency, Simplified.**
- Breaking naming migration from 0.1.0: `Async*` types become `Concur*`, packages move to `com.lemadane.concur`, and modules use `java-concur` names. No legacy wrappers are provided.
- Spring configuration moves from `java.async.*` to `java.concur.*`; the default thread prefix is `java-concur-`.
- Maven Central keeps `io.github.lemadane`; local/GitHub Packages use `com.lemadane.concur`. Repository metadata targets the planned `lemadane/java-concur` rename.
- Existing task execution, Future compatibility, lifecycle, cancellation, timeout, and context propagation contracts are preserved by the rename.
- `allSettled` returns an immutable snapshot of task handles instead of the caller's collection.
- Documented callback execution threads, combinator cancellation ownership, and uncaught-handler limitations.
- **API Naming**: Standardized the public types as `Concur`, `ConcurScope`, `ConcurDecorator`, and `ConcurExecutionException`.
- **Security**: the Spring Security context decorator now gives each operation its own `SecurityContext` copy instead of sharing one mutable instance across concurrent operations.
- **Security**: Request attribute propagation is now opt-in via `java.concur.propagate-request-context=true` (was on by default), because operations that outlive the HTTP request may access recycled request objects.
- The default uncaught exception handler and completion-listener failures are now logged via `System.Logger` instead of being silently swallowed.

### Added
- `ConcurRuntime.scoped(...)` uses the configured runtime for automatic scope cleanup.
- `Concur.isExecuting()` distinguishes physical execution from logical cancellation.
- `ConcurOutcome` and `settledResults(...)` provide immutable terminal outcome snapshots on all facades.
- A named `Runnable` overload for the runtime’s deferred creation factory.

### Fixed
- Timed awaits apply one deadline to result and completion-listener waits; awaiters no longer dispatch callbacks.
- Untimed awaits wait for pre-publication listeners consistently for success, failure, and cancellation.
- Scopes retain unfinished runners without rethrowing failures already consumed through their await/combinator APIs.
- Combinators accept `Collection<? extends Concur<? extends T>>`, including ordinary typed task lists.
- `all`/`any`/`race`/`allSettled` now cancel all participating operations when the awaiting thread is interrupted, instead of orphaning them.
- `Concur.start()` no longer leaves the operation stuck in `RUNNING` when submission fails; the operation transitions to `FAILED` and awaiters unblock.
- `Concur.start()` no longer holds the state lock while submitting to the executor.
- `ConcurScope.close()` now joins the physical runner threads of cancelled children, and concurrent `close()` callers wait for the first close to complete.
- `ConcurRuntime.close()` cancels in-flight operations (including executor-queued operations discarded by `shutdownNow()`), so their awaiters unblock.
- `await()` now returns only after registered `onComplete` listeners have run.
- `lifecycleState()`/`state()` no longer transiently contradict the underlying future's terminal state.
- Combinators validate null collections and null elements consistently.

## [0.1.0-beta.1] - 2026-07-28

### Added
- **Async Lifecycle State Machine**: Added a controlled internal state machine inside the async handle (`CREATED`, `RUNNING`, `SUCCESS`, `FAILED`, `CANCELLED`) to ensure robust execution and prevention of duplicate starts.
- **Awaiting-thread interruption exception**: Introduced a dedicated unchecked exception thrown when the awaiting thread itself is interrupted.
- **awaitAndCancel helper**: Introduced `async.awaitAndCancel(timeout)` method to support explicitly cancelling a operation when its await times out.
- **Default Spring Context Propagation**: Autoconfigured default context decorators for MDC, Spring Security, request context, and locales, composed in a deterministic order.
- **Scope Leak Prevention**: Finished operations are now removed from internal tracking as soon as they complete and are awaited, preventing memory growth.
- **Multi-Module Publishing**: Centrally configured Maven Central compatible publishing with signing, sources/javadocs jars, POM metadata, and local publishing support (`publishToMavenLocal`).
- **POM validation**: Added a Gradle command `validatePom` to verify that generated POM files contain all required metadata.
- **Stress Testing**: Added a Gradle command `stressTest` running JUnit 5 tests tagged with `stress` to verify concurrency correctness under high-load scenarios.
- **JMH Benchmarks**: Added a new `benchmarks` module using JMH to compare direct virtual threads vs library primitives.

### Fixed
- **Async Lifecycle Consistency**: Redesigned the operation completion mechanism so the underlying managed future serves as the single authoritative completion source of truth, preventing custom Async state from diverging.
- **Exactly-Once Completion Listeners**: Ensured completion listeners are triggered exactly once without holding any internal operation-state locks, eliminating duplicate execution races.
- **Decorator Setup/Cleanup Failure Semantics**: Ensured that decorator setup and cleanup failures transition the operation to `FAILED` and properly propagate the exceptions (including suppressing cleanup errors when the user operation also fails).
- **Scope Race Condition**: Resolved the race condition between operation submission and scope closing by synchronizing state checking and operation registration under a `ReentrantLock`.
- **Scope Deadlock**: Prevented deadlocks when a scope's child operation itself calls `scope.close()` by bypassing the `await()` call for the current thread.
- **Interruption flag leak**: Fixed child operation interruption incorrectly setting the interrupt flag of the awaiting thread.
- **Spring dependency bloat**: Fixed hardcoded Spring Boot version runtime constraint by using `compileOnly` scope, enabling consumer applications to manage their own Spring Boot version.
- **Combinator Safety**: Prevented combinators from hanging after decorator-level failures.
- **Scope Ownership**: Changed operation ownership validation to match immutable operation scope IDs rather than set containment. This resolves incorrect `IllegalArgumentException` on repeated `await()` calls of completed and cleaned operations.
