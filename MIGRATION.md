# Migration Guide

This document describes breaking API changes during the beta series.

See the [Async API reference](README.md#complete-api-summary-list) for the move to `Async.start(...)` and instance awaits. Core imports now use `com.lemadane.async.await`.

## Library naming and coordinates

The project is now **The Java Async Await Library**. Update dependencies to
`com.lemadane.async:java-async-await-library:0.1.0-beta.1`, or use
`com.lemadane.async:java-async-await-library-spring-boot-starter:0.1.0-beta.1` for Spring Boot.

Spring integration now uses `com.lemadane.async.spring.JavaAsyncAutoConfiguration`
and `JavaAsyncProperties`. Configuration keys use `java.async.*`, including
`java.async.enabled`, `java.async.thread-name-prefix`, and
`java.async.propagate-request-context`. Update application configuration accordingly.
The default worker prefix is `java-async-`.

Gradle module paths and example directories now begin with `java-async-await-library`.
This is a breaking rename; legacy coordinates and configuration keys are not aliases.
Repository and publishing URLs now target `lemadane/java-async-await-library`; renaming the
hosted GitHub repository is a separate operation from these source changes.

## 1. Exception Handling for Awaiting Interruption

### Old Behavior
When the thread awaiting a operation was interrupted, the library threw a `CancellationException` with the `InterruptedException` as the cause.

### New Behavior
The library now throws a dedicated `com.lemadane.async.await.AsyncInterruptedException` (unchecked), which preserves the original `InterruptedException` as its cause and restores the thread's interrupt flag.

### Migration Action
Update your exception catching blocks to expect `AsyncInterruptedException` instead of `CancellationException` when dealing with awaiting thread interruptions:

```java
// Before
try {
    VT.await(async);
} catch (CancellationException e) {
    if (e.getCause() instanceof InterruptedException) {
        // Handle awaiting thread interruption
    }
}

// After
try {
    async.await();
} catch (AsyncInterruptedException e) {
    // Handle awaiting thread interruption
}
```

---

## 2. Await Timeouts and Async Cancellation

### Old Behavior
Awaiting a operation with a timeout (`VT.await(async, timeout)`) only stopped waiting (throwing `AsyncTimeoutException`) and left the child operation running.

### New Behavior
The default behavior remains the same (stopping waiting without cancelling). However, we have added a new helper `async.awaitAndCancel(timeout)` which explicitly cancels the operation if it times out.

### Migration Action
If you want the operation to be cancelled on timeout, migrate from:

```java
// Before
try {
    VT.await(async, timeout);
} catch (AsyncTimeoutException e) {
    async.cancel(true);
    throw e;
}

// After
async.awaitAndCancel(timeout);
```

---

## 3. Spring Boot Starter Dependency Version Control

### Old Behavior
The Spring Boot Starter hardcoded Spring Boot version `3.3.5` as a transitive runtime dependency.

### New Behavior
The Spring Boot version is now marked as `compileOnly` inside the autoconfigure module and completely omitted from the starter module, allowing the consuming application's dependency management to control it.

### Migration Action
Make sure your application specifies a compatible Spring Boot version (e.g. via parent POM or BOM plugins), as the library starter will no longer force `3.3.5`.

## Completion and scope contracts

`await()` now waits for pre-publication completion listeners for failed and cancelled
outcomes as well as successful ones. Use `get()` when only the future result is needed.
Timed awaits bound both result and listener waiting; they can time out after the result
is available. Callbacks registered after publication run immediately on their registering
thread and are outside that await guarantee.

Scoped instance awaits and scope combinator calls consume their reported outcomes. `close()` still joins
unfinished runners but does not repeat those failures. A timeout or awaiting-thread
interruption does not consume a operation's business failure.

`allSettled` now returns an immutable snapshot. Replace code relying on collection identity
or mutating that result. Use `new ArrayList<>(result)` if a mutable copy is needed.
For value-oriented batch processing, use `settledResults` and the `AsyncOutcome` records.

`isRunning()` is logical state; use `isExecuting()` when checking whether a cancelled
operation is still physically executing. `runtime.scoped(...)` is the configured-runtime
counterpart of `Async.scoped(...)`.
