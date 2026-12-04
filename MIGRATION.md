# Migrating to Java Concur 0.3.0

Java Concur — **Modern Concurrency, Simplified.**

Version 0.3.0 is an intentional breaking naming migration from Java Async Await
Library 0.1.0. The task execution and lifecycle contracts remain unchanged. There
are no legacy aliases or compatibility wrappers. Previously published artifacts
remain unaffected.

## 1. Replace dependency coordinates

| Registry | Previous core coordinates | New core coordinates |
| --- | --- | --- |
| Maven Central | `io.github.lemadane:java-async-await-library:0.1.0` | `io.github.lemadane:java-concur:0.3.0` |
| Local / GitHub Packages | `com.lemadane.async:java-async-await-library:0.1.0` | `com.lemadane.concur:java-concur:0.3.0` |

For Spring Boot, use `java-concur-spring-boot-starter` instead of the core artifact.
The autoconfiguration artifact is `java-concur-spring-boot-autoconfigure`.

These are the prepared 0.3.0 coordinates; availability requires a separate release.
Repository and registry URLs target the planned rename from
`https://github.com/lemadane/java-async-await` to
`https://github.com/lemadane/java-concur`. Until that rename and a release occur,
build locally with `./gradlew publishToMavenLocal` and resolve the new local group.
Future JitPack coordinates use `com.github.lemadane.java-concur` and the new module
names after the repository rename and version tag exist.

## 2. Replace package imports

| Previous package | New package |
| --- | --- |
| `com.lemadane.async.await` | `com.lemadane.concur` |
| `com.lemadane.async.await.internal` | `com.lemadane.concur.internal` |
| `com.lemadane.async.spring` | `com.lemadane.concur.spring` |
| `com.lemadane.async.benchmark` | `com.lemadane.concur.benchmark` |

Internal implementation classes remain internal implementation details.

## 3. Replace type references

| Previous type | New type |
| --- | --- |
| `Async` | `Concur` |
| `AsyncScope` | `ConcurScope` |
| `AsyncRuntime` | `ConcurRuntime` |
| `AsyncDecorator` | `ConcurDecorator` |
| `AsyncOutcome` | `ConcurOutcome` |
| `AsyncExecutionException` | `ConcurExecutionException` |
| `AsyncInterruptedException` | `ConcurInterruptedException` |
| `AsyncTimeoutException` | `ConcurTimeoutException` |
| `JavaAsyncAutoConfiguration` | `ConcurAutoConfiguration` |
| `JavaAsyncProperties` | `ConcurProperties` |
| `LocaleAsyncTaskDecorator` | `LocaleConcurTaskDecorator` |
| `MdcAsyncTaskDecorator` | `MdcConcurTaskDecorator` |
| `RequestContextAsyncTaskDecorator` | `RequestContextConcurTaskDecorator` |
| `SecurityAsyncTaskDecorator` | `SecurityConcurTaskDecorator` |
| `AsyncBenchmark` | `ConcurBenchmark` |
| `JavaAsyncExample` | `JavaConcurExample` |

`AggregateException`, `ScopedOperation`, `VirtualThreadLauncher`, and
`ExceptionSupport` retain their names in the new packages. Standard Java and
Spring APIs retain their original names.

```java
import com.lemadane.concur.Concur;

Concur<Customer> customerTask = Concur.start(() -> customerService.findById(customerId));
Customer customer = customerTask.await();
```

All overloads and generic contracts remain available. Keep `await()`; do not
replace it with `join()`. `Concur` continues to implement `Future`.

## 4. Replace Spring configuration prefixes and bean references

Replace `java.async.*` with `java.concur.*`. The defaults are:

```properties
java.concur.enabled=true
java.concur.thread-name-prefix=java-concur-
java.concur.propagate-request-context=false
```

These properties are optional. Task bodies always execute on virtual threads,
including with custom executors. `spring.threads.virtual.enabled` is not required.
`java.concur.enabled` controls bean auto-configuration, not the task thread type.

The default worker prefix changes from `java-async-` to `java-concur-`. Update any
thread-name filters. If referencing beans by name, replace `asyncRuntime` with
`concurRuntime`, and `defaultAsyncTaskDecorator` with `defaultConcurTaskDecorator`.
Custom bean types still take precedence via `@ConditionalOnMissingBean`.

MDC, locale, and security context propagation remain enabled when their supporting
classes are available. Security contexts remain isolated per task. Request context
propagation remains opt-in and should only be used when tasks finish within the
originating request.

## 5. Update exception handlers

Use `ConcurExecutionException`, `ConcurInterruptedException`, and
`ConcurTimeoutException` in imports and catch clauses. Unchecked task failures
still propagate directly. Awaiting-thread interruption still restores the caller's
interrupt flag; interruption within a task does not set the awaiting thread's flag.
`await(timeout)` only limits waiting; `awaitAndCancel(timeout)` also requests
cooperative cancellation when the timeout expires.

## 6. Update custom runtimes and decorators

Use `ConcurRuntime.builder()` and implement `ConcurDecorator`. The decorator's
`decorate(Runnable)` contract, composition order, context cleanup, executor
ownership, and runtime shutdown behavior are unchanged. Update fully qualified
class names in reflection, configuration, and custom integrations.

Gradle modules now use `java-concur`, `java-concur-spring-boot-autoconfigure`, and
`java-concur-spring-boot-starter`. Example paths are `examples/java-concur-java` and
`examples/java-concur-spring-boot`. Update scripts that refer to the old paths.

## 7. Rebuild and test your application

Remove old dependencies, rebuild, and run application tests on Java 21 or newer.
Bytecode targets Java 21; Java 25 is recommended for development. No preview flags
are required. Review cancellation, timeout, context propagation, and bean lookup
paths in your application after migration.

Scopes still join unfinished runners. Task cancellation remains cooperative.
Combinators retain their input-ownership and cancellation rules; settled collections
remain immutable. `await()` waits for pre-publication completion listeners, whereas
`get()` waits only for the future result. Late listeners execute on their registering
thread. These contracts are detailed in the [API reference](README.md#complete-api-summary-list).
