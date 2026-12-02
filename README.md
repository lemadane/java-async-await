# The Java Async Await Library

The Java Async Await Library provides virtual-thread concurrency for Java 21+ and Spring Boot applications, with explicit `Async.start(...)` and instance `await()` operations.

Using explicit start and await operations, this library does NOT introduce new Java language keywords. Instead, `async.await()` is a blocking operation on the current thread (which is extremely cheap on virtual threads).

> [!NOTE]
> **Project Maturity**: This project is currently in the **Beta** phase. All race and stress tests pass, but api signatures are subject to minor tweaks before stable release.

---

## Requirements

- **Build JDK**: JDK 21 or newer (Java 25 recommended)
- **Runtime Environment**: Java 21 or newer
- **Bytecode Target**: Java 21 (`options.release = 21`)
- **Preview Features**: None required (standard non-preview API)

---

## Installation

### Maven Central

```groovy
repositories {
    mavenCentral()
}
dependencies {
    implementation 'io.github.lemadane:java-async-await-library:0.1.0-beta.1'
    // For Spring Boot applications, use the starter instead:
    // implementation 'io.github.lemadane:java-async-await-library-spring-boot-starter:0.1.0-beta.1'
}
```

```xml
<dependency>
    <groupId>io.github.lemadane</groupId>
    <artifactId>java-async-await-library</artifactId>
    <version>0.1.0-beta.1</version>
</dependency>
```

### JitPack

> [!NOTE]
> **JitPack**: Use the repository and module coordinates below for `0.1.0-beta.1`.
> JitPack coordinates follow the hosted repository name, `lemadane/java-async-await`.
> For local development, use `publishToMavenLocal` with the `com.lemadane.async` group.

#### Gradle (Groovy)

```groovy
repositories {
    mavenCentral()
    maven { url = uri("https://jitpack.io") }
}

dependencies {
    implementation 'com.github.lemadane.java-async-await:java-async-await-library:0.1.0-beta.1'
}
```

#### Maven

```xml
<repositories>
    <repository>
        <id>jitpack.io</id>
        <url>https://jitpack.io</url>
    </repository>
</repositories>

<dependency>
    <groupId>com.github.lemadane.java-async-await</groupId>
    <artifactId>java-async-await-library</artifactId>
    <version>0.1.0-beta.1</version>
</dependency>
```

---

## Quick Start (Plain Java)

```java
import com.lemadane.async.await.Async;

public class CustomerDashboard {

    public Dashboard loadCustomerDashboard(String id) {
        
        // Immediate parallel submission on virtual threads
        Async<Customer> findCustomer = Async.start(() -> customerService.findRequired(id));
        Async<List<Order>> findCustomerOrders = Async.start(() -> orderService.findForCustomer(id));

        // Await results
        Customer customer = findCustomer.await();
        List<Order> orders = findCustomerOrders.await();

        return new Dashboard(customer, orders);
    }
}
```

---

## Complete API Summary List

Here is the master quick-reference list of all public APIs provided by `com.lemadane.async.await`:

### 1. Default Runtime Operations (`com.lemadane.async.await.Async`)
| API Method | Summary | Detailed Link |
| :--- | :--- | :--- |
| `Async.start(Callable<T>)` | Submits a value-returning operation on a virtual thread. | [Details & Example](#1-async-creation--execution) |
| `Async.start(String name, Callable<T>)` | Submits a named value-returning operation. | [Details & Example](#1-async-creation--execution) |
| `Async.start(Runnable)` | Submits a side-effect operation on a virtual thread. | [Details & Example](#1-async-creation--execution) |
| `Async.start(String name, Runnable)` | Submits a named side-effect operation. | [Details & Example](#1-async-creation--execution) |
| `Async.scope()` | Creates a new structured `AsyncScope` (`try-with-resources`). | [Details & Example](#3-structured-concurrency-scopes) |
| `Async.scoped(ScopedOperation<T>)` | Executes operation inside an auto-closing scope. | [Details & Example](#3-structured-concurrency-scopes) |
| `Async.all(Collection<Async<T>>)` | Fail-fast parallel all; returns `List<T>` or throws on error. | [Details & Example](#4-promise-combinators) |
| `Async.any(Collection<Async<T>>)` | Returns first successful result; throws `AggregateException` if all fail. | [Details & Example](#4-promise-combinators) |
| `Async.race(Collection<Async<T>>)` | Returns/rethrows outcome of whichever async settles first. | [Details & Example](#4-promise-combinators) |
| `Async.allSettled(Collection<Async<T>>)` | Returns settled handles; wait interruption still throws. | [Details & Example](#4-promise-combinators) |
| `Async.settledResults(Collection<Async<T>>)` | Returns immutable success, failure, or cancellation outcomes. | [Details & Example](#completion-deadlines-and-ownership) |

### 2. Async Handle (`com.lemadane.async.await.Async<T>`)
| API Method | Summary | Detailed Link |
| :--- | :--- | :--- |
| `async.await()` | Cheaply blocks until async finishes and unwraps result. | [Details & Example](#2-awaiting--timeout-control) |
| `async.await(Duration)` | Awaits up to timeout; throws `AsyncTimeoutException` (no cancel). | [Details & Example](#2-awaiting--timeout-control) |
| `async.awaitAndCancel(Duration)` | Awaits up to timeout and **cancels** async on expiration. | [Details & Example](#2-awaiting--timeout-control) |
| `async.start()` | Starts execution if async is in `CREATED` state. | [Details & Example](#1-async-creation--execution) |
| `async.onComplete(Runnable)` | Registers an exactly-once completion listener. | [Details & Example](#5-async-lifecycle--completion-callbacks) |
| `async.lifecycleState()` | Returns internal `Async.State` (`CREATED`, `RUNNING`, `SUCCESS`, `FAILED`, `CANCELLED`). | [Details & Example](#5-async-lifecycle--completion-callbacks) |
| `async.state()` | Overrides JDK `Future.state()`. | [Details & Example](#5-async-lifecycle--completion-callbacks) |
| `async.cancel()` / `async.cancel(boolean)` | Cancels execution and interrupts virtual thread. | [Details & Example](#5-async-lifecycle--completion-callbacks) |
| `async.isRunning()` | Reports logical running status; false after cancellation. | [Details & Example](#5-async-lifecycle--completion-callbacks) |
| `async.isVirtualThread()` | Returns `true` if executing on a virtual thread. | [Details & Example](#5-async-lifecycle--completion-callbacks) |
| `async.name()` | Returns logical name of async. | [Details & Example](#5-async-lifecycle--completion-callbacks) |

### 3. Structured Scope (`com.lemadane.async.await.AsyncScope`)
| API Method | Summary | Detailed Link |
| :--- | :--- | :--- |
| `scope.start(...)` | Spawns an async bound to scope lifecycle. | [Details & Example](#3-structured-concurrency-scopes) |
| `async.await()` / `async.await(timeout)` | Awaits a child and records its consumed outcome in the owning scope. | [Details & Example](#3-structured-concurrency-scopes) |
| `async.awaitAndCancel(timeout)` | Awaits up to timeout and cancels async on expiration. | [Details & Example](#3-structured-concurrency-scopes) |
| `scope.all(...)` / `scope.any(...)` / `scope.race(...)` / `scope.allSettled(...)` / `scope.settledResults(...)` | Scope-bound combinators. | [Details & Example](#4-promise-combinators) |
| `scope.close()` | Auto-closes scope, joining active child asyncs. | [Details & Example](#3-structured-concurrency-scopes) |

### 4. Custom Runtime & Context Decorators (`com.lemadane.async.await.AsyncRuntime`)
| API Method | Summary | Detailed Link |
| :--- | :--- | :--- |
| `runtime.start(...)` | Starts an async using this runtime’s executor and decorators. | [Details & Example](#1-async-creation--execution) |
| `AsyncRuntime.builder()` | Configures thread prefix, decorators, exception handlers, or executors. | [Details & Example](#6-custom-runtime-configuration--context-decorators) |
| [Deferred creation factory](src/main/java/com/lemadane/async/await/AsyncRuntime.java) | Instantiates unstarted async in `CREATED` state. | [Details & Example](#1-async-creation--execution) |
| `AsyncDecorator.decorate(Runnable)` | Captures context on caller thread and restores on virtual thread. | [Details & Example](#6-custom-runtime-configuration--context-decorators) |

---

## Using in Spring Boot Applications

### Step 1: Add Spring Boot Starter Dependency

Configure the JitPack repository as shown in [Installation](#installation).

**Gradle (Groovy):**
```groovy
dependencies {
    implementation 'com.github.lemadane.java-async-await:java-async-await-library-spring-boot-starter:0.1.0-beta.1'
}
```

**Maven (`pom.xml`):**
```xml
<dependency>
    <groupId>com.github.lemadane.java-async-await</groupId>
    <artifactId>java-async-await-library-spring-boot-starter</artifactId>
    <version>0.1.0-beta.1</version>
</dependency>
```

### Step 2: Configure Properties (`application.properties` or `application.yml`)

```properties
java.async.enabled=true
java.async.thread-name-prefix=booking-async-
```

### Step 3: Inject `AsyncRuntime` into Spring Components

The starter automatically provides an `AsyncRuntime` bean in the application context.

```java
@Service
public class DashboardService {

    final AsyncRuntime asyncRuntime;

    public DashboardService(AsyncRuntime asyncRuntime) {
        this.asyncRuntime = asyncRuntime;
    }

    public DashboardResponse getDashboard(String customerId) {
        try (AsyncScope scope = asyncRuntime.scope()) {
            Async<CustomerDto> fetchCustomer = scope.start("load-customer",
                    () -> customerClient.fetchCustomer(customerId));
            
            Async<List<OrderDto>> fetchOrders = scope.start("load-orders",
                    () -> orderClient.fetchOrders(customerId));

            // Await both results
            CustomerDto customer = fetchCustomer.await();
            List<OrderDto> orders = fetchOrders.await();

            return new DashboardResponse(customer, orders);
        }
    }
}
```

### Step 4: Automatic Thread Context Propagation

The starter automatically detects and configures context decorators in a deterministic order:
1. **LocaleContext** (`LocaleContextHolder`)
2. **MDC** (`org.slf4j.MDC`)
3. **RequestAttributes** (`RequestContextHolder`) — **opt-in** via `java.async.propagate-request-context=true`
4. **SecurityContext** (`SecurityContextHolder`)

> **Security notes:**
> * Each async receives its own copy of the `SecurityContext` (sharing the captured `Authentication`), so an async that re-authenticates or clears its context cannot affect sibling asyncs or the request thread.
> * Request attribute propagation is **disabled by default**. The propagated `RequestAttributes` reference the live HTTP request; an async that outlives the request may access a recycled request object and observe another request's data. Enable it only when every request-bound async is awaited before the request completes (e.g. inside an `AsyncScope`).

If you need to configure your own custom `AsyncDecorator`, define it as a `@Bean`:
```java
@Configuration
public class AsyncConfig {
    @Bean
    public AsyncDecorator customAsyncDecorator() {
        return operation -> {
            // custom context capture and restore...
            return operation;
        };
    }
}
```
If a custom `AsyncDecorator` bean is present, the default composite autoconfiguration backs off.

---

## API Feature Reference

This section provides a complete reference of all API functions, their purpose, detailed explanations, and code examples.

### 1. Async Creation & Execution

#### `Async.start(Callable<T>)` / `Async.start(String name, Callable<T>)`
* **Description**: Submits a value-returning operation (`Callable`) for immediate execution on a virtual thread.
* **Use Case**: Used for initiating asynchronous background computation that produces a result.
* **Code Example**:
  ```java
  Async<Customer> async = Async.start("fetch-customer", () -> customerService.find(id));
  ```

#### `Async.start(Runnable)` / `Async.start(String name, Runnable)`
* **Description**: Submits a side-effect operation (`Runnable`) for immediate execution on a virtual thread.
* **Use Case**: Used for fire-and-forget or side-effect asyncs (e.g. audit logging, sending notifications).
* **Code Example**:
  ```java
  Async<Void> auditAsync = Async.start("audit-log", () -> auditLogger.logEvent("login", userId));
  ```

#### Deferred execution with `async.start()`

Use the [runtime’s deferred creation factory](src/main/java/com/lemadane/async/await/AsyncRuntime.java)
to create an `Async` in the `CREATED` state. This separates creation from execution.
Once you have an unstarted handle, start it when needed:

```java
async.start();
String result = async.await();
```

---

### 2. Awaiting & Timeout Control

#### `async.await()`
* **Description**: Cheaply blocks the current thread until the async completes and unwraps the result.
* **Use Case**: Primary method for consuming an asynchronous async's output.
* **Code Example**:
  ```java
  Async<User> userAsync = Async.start(() -> userService.get(id));
  User user = userAsync.await();
  ```

#### `async.await(Duration timeout)`
* **Description**: Awaits an async up to a specified maximum duration. If the duration elapses before completion, throws `AsyncTimeoutException` **without** cancelling the background async.
* **Use Case**: Soft timeouts where you want to stop waiting on the caller thread but allow the background async to finish.
* **Code Example**:
  ```java
  try {
      Data data = async.await(Duration.ofSeconds(2));
  } catch (AsyncTimeoutException e) {
      System.out.println("Wait timed out, async is still running in background");
  }
  ```

#### `async.awaitAndCancel(Duration timeout)`
* **Description**: Awaits an async up to a specified duration and **automatically cancels** the async if the timeout elapses.
* **Use Case**: Timeouts where unfinished work should receive a cooperative cancellation request.
* **Code Example**:
  ```java
  try {
      Data data = async.awaitAndCancel(Duration.ofSeconds(2));
  } catch (AsyncTimeoutException e) {
      System.out.println("Wait timed out and background async was cancelled!");
  }
  ```

---

### 3. Structured Concurrency Scopes

#### `Async.scope()` / `try (AsyncScope scope = Async.scope())`
* **Description**: Creates a new structured concurrency scope (`AutoCloseable`). All asyncs spawned in the scope are bound to its lifecycle.
* **Use Case**: Resource management ensuring child asyncs are joined or cleaned up when leaving a block.
* **Code Example**:
  ```java
  try (AsyncScope scope = Async.scope()) {
      Async<Customer> t1 = scope.start(() -> loadCustomer(id));
      Async<Orders> t2 = scope.start(() -> loadOrders(id));
      return new Summary(t1.await(), t2.await());
  }
  ```

#### `Async.scoped(ScopedOperation<T>)`
* **Description**: Functional lambda wrapper that manages opening, executing, and closing an `AsyncScope` automatically.
* **Use Case**: Clean, single-expression functional scoping.
* **Code Example**:
  ```java
  CustomerSummary summary = Async.scoped(scope -> {
      Async<Customer> t1 = scope.start(() -> loadCustomer(id));
      Async<Orders> t2 = scope.start(() -> loadOrders(id));
      return new CustomerSummary(t1.await(), t2.await());
  });
  ```

---

### 4. Promise Combinators

#### `Async.all(Collection<Async<T>>)`
* **Description**: Awaits all asyncs. If any async fails, it immediately **fails-fast**, cancels all other asyncs in the collection, and propagates the failure (checked exceptions are wrapped in `AsyncExecutionException`).
* **Use Case**: Parallel execution where all sub-operations are strictly required.
* **Code Example**:
  ```java
  List<String> results = Async.all(Arrays.asList(
      Async.start(() -> fetchServiceA()),
      Async.start(() -> fetchServiceB())
  ));
  ```

#### `Async.any(Collection<Async<T>>)`
* **Description**: Awaits and returns the result of the **first async that succeeds**. If all asyncs fail, throws `AggregateException` containing all failures.
* **Use Case**: Redundant fail-over requests across multiple providers or mirrors.
* **Code Example**:
  ```java
  String data = Async.any(Arrays.asList(
      Async.start(() -> fetchPrimaryMirror()),
      Async.start(() -> fetchSecondaryMirror())
  ));
  ```

#### `Async.race(Collection<Async<T>>)`
* **Description**: Awaits and returns the outcome (value or exception) of whichever async **settles first** (succeeds, fails, or cancels), cancelling remaining asyncs.
* **Use Case**: Performance benchmarking or competitive execution across algorithms.
* **Code Example**:
  ```java
  String fastest = Async.race(Arrays.asList(
      Async.start(() -> algorithmA()),
      Async.start(() -> algorithmB())
  ));
  ```

#### `Async.allSettled(Collection<Async<T>>)`
* **Description**: Awaits all async outcomes and returns an immutable snapshot of the async handles. Operation failures do not throw; interruption of the waiting thread still throws and cancels the inputs.
* **Use Case**: Bulk processing or audit logging where individual failures should be inspected rather than aborting.
* **Code Example**:
  ```java
  Collection<Async<? extends String>> settled = Async.allSettled(asyncs);
  for (Async<? extends String> async : settled) {
      if (async.lifecycleState() == Async.State.SUCCESS) {
          System.out.println("Result: " + async.await());
      } else {
          System.out.println("State: " + async.lifecycleState());
      }
  }
  ```

---

### 5. Async Lifecycle & Completion Callbacks

#### `async.onComplete(Runnable listener)`
* **Description**: Registers an exactly-once callback listener triggered when the async reaches a terminal state. Runs immediately if the async is already completed.
* **Use Case**: Reactive notifications, logging, or metrics recording upon async completion.
* **Code Example**:
  ```java
  Async<Order> async = Async.start(() -> processOrder(id));
  async.onComplete(() -> metrics.increment("orders.processed"));
  ```

#### `async.lifecycleState()` / `async.state()`
* **Description**: Queries the current state (`CREATED`, `RUNNING`, `SUCCESS`, `FAILED`, `CANCELLED`).
* **Use Case**: Non-blocking status inspection.
* **Code Example**:
  ```java
  if (async.lifecycleState() == Async.State.RUNNING) {
      System.out.println("Operation is still processing...");
  }
  ```

#### `async.cancel()` / `async.cancel(boolean mayInterruptIfRunning)`
* **Description**: Cancels execution of the async and interrupts its virtual thread if running.
* **Use Case**: Manual cancellation when results are no longer required.
* **Code Example**:
  ```java
  boolean cancelled = async.cancel(true);
  ```

#### `async.isRunning()` / `async.isExecuting()` / `async.isVirtualThread()` / `async.name()`
* **Description**: Diagnostic helpers to inspect running state, virtual thread backing, and async name.
* **Code Example**:
  ```java
  System.out.println("Operation " + async.name() + " isVirtual=" + async.isVirtualThread());
  ```

---

### 6. Custom Runtime Configuration & Context Decorators

#### `AsyncRuntime.builder()`
* **Description**: Configures custom runtime settings: `threadNamePrefix`, [context decorators](src/main/java/com/lemadane/async/await/AsyncRuntime.java), `uncaughtExceptionHandler`, and `executorService`.
* **Use Case**: Application customization for custom thread naming, error handling, or context propagation.
* **Code Example**:
  ```java
  AsyncRuntime runtime = AsyncRuntime.builder()
      .threadNamePrefix("my-app-worker-")
      .build();
  ```

#### `AsyncDecorator` / `.andThen(...)`
* **Description**: Functional interface for capturing caller context (e.g. MDC, Security, Request Attributes) on the submitting thread and restoring/cleaning up on the virtual thread.
* **Use Case**: Context propagation across thread boundaries.
* **Code Example**:
  ```java
  AsyncDecorator mdcDecorator = operation -> {
      Map<String, String> callerMdc = MDC.getCopyOfContextMap();
      return () -> {
          MDC.setContextMap(callerMdc);
          try {
              operation.run();
          } finally {
              MDC.clear();
          }
      };
  };
  ```

---

## Features & Usage

### Timeouts

We distinguish between two timeout modes:
- **Await timeout only** (keeps async running):
  ```java
  try {
      Customer customer = async.await(Duration.ofSeconds(2));
  } catch (AsyncTimeoutException e) {
      System.out.println("Wait timed out, but async is still running!");
  }
  ```
- **Await and cancel on timeout**:
  ```java
  try {
      Customer customer = async.awaitAndCancel(Duration.ofSeconds(2));
  } catch (AsyncTimeoutException e) {
      System.out.println("Wait timed out and async was cancelled!");
  }
  ```

### Cancellation

Async operations can be cancelled, which transitions their state to `CANCELLED` and interrupts their thread if running:
```java
Async<Customer> async = Async.start(() -> customerService.findRequired(id));
boolean cancelled = async.cancel(true); // returns true if transitioned to CANCELLED
```

### Completion, deadlines, and ownership

- `get()` and `get(timeout, unit)` follow `Future` result semantics and do not wait for callbacks.
- `await()` waits for the result and listeners registered before completion publication,
  including on failure and cancellation. A listener awaiting its own async skips the
  listener wait to avoid waiting for itself.
- `await(Duration)` uses one budget for the result and listener waits. It can time out
  while `isDone()` is true, without changing the async outcome. A later await can still
  retrieve it. Awaiters never take over callback dispatch.
- Pre-publication callbacks run on the completion publisher (normally the worker;
  cancellation or submission rejection can publish on the caller). Later callbacks run
  immediately on the registering thread, can overlap earlier callbacks, and are not
  included in another caller's await guarantee. Keep callbacks short and avoid cyclic waits.
- `awaitAndCancel` requests cancellation on timeout. Cancellation is cooperative and
  its synchronous callbacks may add cleanup time; the timeout bounds waiting, not cleanup.
- `isRunning()` describes logical async state. `isExecuting()` reports a runner that has
  started but not exited, including after cancellation and during listener dispatch.
- A scope remembers outcomes consumed through its children's instance awaits and its combinators and does not
  report those failures again from `close()`. It still joins their runners. A timeout or
  wait interruption does not consume a business failure. Unobserved child failures can
  still be reported at close.
- `all`, `any`, and `race` assume ownership of their inputs: `all` cancels siblings on
  failure; `any` and `race` cancel losers. Interruption cancels inputs for every combinator,
  including `allSettled` and `settledResults`. Sharing those asyncs with other workflows
  also exposes those workflows to cancellation.
- `uncaughtExceptionHandler` handles thread infrastructure failures for the default
  launcher. Operation and decorator failures are captured in the future and retrieved through
  await/get. Custom executors own their thread handlers.

Use `runtime.scoped(operation)` when the scope must use a configured runtime's executor
and decorators. `Async.scoped(operation)` uses the default runtime.

For immutable outcome snapshots, use `Async.settledResults(asyncs)`,
`runtime.settledResults(asyncs)`, or `scope.settledResults(asyncs)`:

```java
List<Async<String>> asyncs = List.of(Async.start(() -> "paid"));
List<AsyncOutcome<String>> outcomes = Async.settledResults(asyncs);
for (AsyncOutcome<String> outcome : outcomes) {
    switch (outcome) {
        case AsyncOutcome.Success<String> success -> System.out.println(success.value());
        case AsyncOutcome.Failure<String> failure -> System.out.println(failure.cause());
        case AsyncOutcome.Cancelled<String> cancelled -> System.out.println("cancelled");
    }
}
```

The list and outcome records are immutable; result values and failure causes are retained
by reference. `allSettled` remains available for callers needing async handles, but its
returned collection is now an immutable snapshot rather than the original collection.
All combinators accept ordinary `List<Async<T>>` variables.

### Async State & Lifecycle

Every `Async` is backed by a managed future which serves as the **single authoritative completion source**. The async goes through a strict state machine represented by the `Async.State` enum:
- `CREATED`: Async instantiated but not yet started (e.g. unstarted asyncs).
- `RUNNING`: Virtual thread started and currently executing the async operation.
- `SUCCESS`: Async completed successfully returning a value (or null).
- `FAILED`: Async completed with an exception.
- `CANCELLED`: Async was explicitly cancelled.

#### Guarantees

- **Authoritative Future Truth**: The async's lifecycle transition occurs inside the underlying the underlying future completion callback (`done()`), matching the future's terminal outcome.
- **Single Terminal State Transition**: A async transitions to exactly one terminal state (`SUCCESS`, `FAILED`, or `CANCELLED`) exactly once. No terminal state may transition to any other state (e.g., calling `cancel()` after completion returns `false` and leaves the state unchanged).
- **Exactly-Once Listeners**: Completion listeners execute at most once, only after reaching a terminal state. Listeners registered before completion run upon completion, and those registered after completion run immediately. No lock is held during listener callback execution.
- **Decorator Correctness**: The entire execution chain (decorator setup, user operation execution, decorator cleanup/restore) is wrapped in the future's callable.
  - If decorator setup or cleanup fails, the async transitions to `FAILED` and propagates the error.
  - If both user execution and decorator cleanup fail, the user exception is thrown as the primary exception, and the cleanup exception is added as a suppressed exception.
- **Thread Safety**: Multiple threads may await/query the same async concurrently and safely.

You can inspect the state in two ways:
- **Internal State**: `async.lifecycleState()` returns `Async.State`.
- **JDK 21 standard**: `async.state()` overrides `Future.state()` and maps the internal state to the standard Java `java.util.concurrent.Future.State` enum.

### AsyncScope Concurrency & Safety

The library's `AsyncScope` is a lightweight, non-preview alternative to Java’s preview structured-concurrency API. It offers:
- **Atomic Operations**: Submissions and scope closure are fully synchronized under a lock. Async operations will never leak or start after the scope transitions to closed.
- **Deadlock-Free Self-Close**: If an async running inside a scope calls `scope.close()` (for example, on a panic/fail-fast path), it does not deadlock waiting for itself.
- **Automatic Leak Prevention**: Completed child asyncs are auto-removed from the scope's internal tracking, preventing unbounded memory growth.

### Resource Ownership

- **Library-owned executor**: If `AsyncRuntime` creates the executor (or runs directly on virtual threads), the runtime closes it when `close()` is called.
- **Caller-provided executor**: If you supply your own `ExecutorService` via the builder:
  ```java
  AsyncRuntime runtime = AsyncRuntime.builder()
      .executorService(myExecutor, false) // false means runtime does NOT own it
      .build();
  ```
  The caller remains responsible for shutting down their own executor.

### Promise Combinators (JavaScript-like Coordination)

The library provides static facade and scope-bound combinators equivalent to JavaScript's Promise helpers.

#### 1. `all` vs `Promise.all()`

* **Concept**: Awaits all asyncs. If *any* async fails or is cancelled, it immediately fails-fast, cancels all other asyncs in the collection, and propagates the failure. Returns the list of results in the input order.
* **Semantic Difference**: JavaScript's `Promise.all()` rejects immediately but does *not* cancel the other running promises (since standard JavaScript Promises are not cancellable). Java's `Async.all()` automatically cancels and interrupts all other asyncs in the collection upon failure to prevent resource leakage on virtual threads.

##### JavaScript Example:
```javascript
try {
  const results = await Promise.all([
    fetch('/api/users'),
    fetch('/api/products')
  ]);
  console.log(results);
} catch (error) {
  console.error("One of the requests failed", error);
}
```

##### Java Example:
```java
try {
  List<Object> results = Async.all(Arrays.asList(
    Async.start(() -> userService.loadUsers()),
    Async.start(() -> productService.loadProducts())
  ));
  System.out.println(results);
} catch (AsyncExecutionException e) {
  System.err.println("One of the asyncs failed: " + e.getCause());
}
```

---

#### 2. `any` vs `Promise.any()`

* **Concept**: Awaits and returns the result of the first async that successfully completes. If all asyncs fail, throws an `AggregateException` containing all individual failures.

##### JavaScript Example:
```javascript
try {
  const fastestSuccess = await Promise.any([
    fetchFromMirrorA(),
    fetchFromMirrorB()
  ]);
  console.log(fastestSuccess);
} catch (aggregateError) {
  console.error("All mirrors failed", aggregateError.errors);
}
```

##### Java Example:
```java
try {
  String fastestSuccess = Async.any(Arrays.asList(
    Async.start(() -> fetchFromMirrorA()),
    Async.start(() -> fetchFromMirrorB())
  ));
  System.out.println(fastestSuccess);
} catch (AggregateException e) {
  System.err.println("All asyncs failed:");
  e.getCauses().forEach(System.err::println);
}
```

---

#### 3. `race` vs `Promise.race()`

* **Concept**: Awaits and returns the result or exception of the first async that completes (either succeeds, fails, or cancels), and cancels all other asyncs in the set.

##### JavaScript Example:
```javascript
try {
  const winner = await Promise.race([
    fetchData(),
    delay(2000).then(() => { throw new Error("Timeout"); })
  ]);
  console.log(winner);
} catch (error) {
  console.error("Failed or timed out first", error);
}
```

##### Java Example:
```java
try {
  String winner = Async.race(Arrays.asList(
    Async.start(() -> fetchData()),
    Async.start(() -> {
      Thread.sleep(2000);
      throw new RuntimeException("Timeout");
    })
  ));
  System.out.println(winner);
} catch (RuntimeException e) {
  System.err.println("Failed or timed out first: " + e.getMessage());
}
```

---

#### 4. `allSettled` vs `Promise.allSettled()`

* **Concept**: Awaits all asyncs to complete (succeed, fail, or cancel) without throwing exceptions, returning them for outcome inspection.

##### JavaScript Example:
```javascript
const outcomes = await Promise.allSettled([
  fetch('/api/users'),
  fetch('/api/bad-url')
]);

outcomes.forEach(outcome => {
  if (outcome.status === 'fulfilled') {
    console.log("Success:", outcome.value);
  } else {
    console.log("Failed:", outcome.reason);
  }
});
```

##### Java Example:
```java
Collection<Async<? extends String>> settled = Async.allSettled(Arrays.asList(
  Async.start(() -> loadUsers()),
  Async.start(() -> { throw new RuntimeException("Failed endpoint"); })
));

for (Async<? extends String> async : settled) {
  if (async.lifecycleState() == Async.State.SUCCESS) {
    System.out.println("Success: " + async.await());
  } else {
    System.out.println("Failed: " + async.lifecycleState());
  }
}
```

---

## Exception & Interruption Semantics

- **Unchecked Exceptions / Errors**: Propagated directly to the awaiting thread without double-wrapping.
- **Checked Exceptions**: Wrapped in `AsyncExecutionException` preserving the original cause.
- **Awaiting-Thread Interruption**: Restores the awaiting thread's interrupt flag and throws `AsyncInterruptedException`.
- **Child-Async Interruption**: Wrapped in `AsyncExecutionException` as a standard checked exception; does NOT set the interrupt flag of the awaiting thread.

---

## Design Philosophy & Limitations

### Why Blocking is Preferred Over Callback Chaining

Unlike traditional asynchronous programming in Java (e.g. `CompletableFuture`), this library does not support callback chaining (like `.then()` or `.catch()`). This is by design: with Java 21 Virtual Threads, blocking is extremely cheap. Instead of writing complex reactive/callback chains, you can write clean, sequential Java code:

```java
// Avoid complex callback chaining (e.g. CompletableFuture style):
Async<String> async = Async.start(() -> loadData())
                      .thenApply(data -> process(data))
                      .exceptionally(err -> fallback());

// Prefer clean sequential blocking syntax on a Virtual Thread:
Async.start(() -> {
    try {
        String data = loadData();
        return process(data);
    } catch (Exception e) {
        return fallback();
    }
});
```

### Limitations
- `async.await()` blocks the awaiting thread. While blocking a virtual thread is very inexpensive, awaiting on a platform thread occupies that platform thread.
- This library does not add asynchronous callbacks or reactives; it is intended for clean sequential blocking syntax in Java.

---

## Build & Test Instructions

Build project:
```bash
./gradlew build
```

Run tests:
```bash
./gradlew test
```

Run application end-to-end tests only (these also run with `test`):
```bash
./gradlew e2eTest
```

These consumer-package tests use public APIs, real workers, and Spring bean wiring.
Downstream services are controlled in-process fixtures; latches and barriers coordinate
concurrency without relying on sleep-based timing.

| API surface | Application scenarios |
| --- | --- |
| `Async.start`, `runtime.start`, `scope.start`, and instance awaits | Parallel checkout, callable/runnable overloads, names, results, failures, deadlines, and interrupted requests |
| `all`, `any`, `race`, `allSettled` on default-runtime, custom-runtime, and scope APIs | Success/failure/cancellation matrix, fail-fast sibling cancellation, fallback, mixed audit outcomes, interruption, and invalid inputs |
| `Async` and `Future` methods | Lazy exports, callbacks, lifecycle inspection, repeat start, timed/untimed retrieval, immediate results/errors, and cancellation before dispatch |
| Scope lifecycle, `Async.scoped`, and `runtime.scoped` | Request cleanup after business failures, checked exception translation, ownership rejection, cancellation, and repeated close |
| Runtime builder and lifecycle | Named workers, custom executors, queued work at shutdown, executor ownership, deferred submission, and rejection |
| `AsyncDecorator` composition | Trace propagation, ordering, identity, setup/cleanup failures, and preserved business exceptions |
| Spring auto-configuration and decorators | Concurrent customer isolation, locale/MDC/security propagation, opt-in request attributes, reused-worker restoration, and application shutdown |

`ApiContractEndToEndTest` runs in the separate Java consumer module against the library dependency.
It covers blocked completion listeners for success/failure/cancellation, timed versus
result-only waits, callback threads, handled scope failures while a runner is finishing,
unobserved failures after listener timeouts, typed combinator inputs, shared-async
cancellation across requests, physical execution after cancellation, configured checkout
error handling, and immutable mixed-outcome batch responses.

The suites cover these explicit contracts, not every possible thread interleaving;
`stressTest` separately exercises concurrency races.

Measure line and branch coverage across the library, Spring support, and examples:
```bash
./gradlew jacocoAggregateReport
```

This command runs all unit, application E2E, and stress test asyncs and merges their
JaCoCo execution data. E2E coverage of library code is included, even when the tests
live in a consumer module. Repeated execution of a scenario does not double-count
covered lines or branches. Benchmark harnesses are excluded from the report.

- HTML: `build/reports/jacoco/aggregate/html/index.html`
- XML: `build/reports/jacoco/aggregate/coverage.xml`
- Per-module reports: `./gradlew jacocoTestReport` (each module's own test execution)

CI generates and uploads a separate coverage artifact for Java 21 and Java 25.
Coverage is measured without a minimum-percentage gate; uncovered branches remain
visible rather than being excluded to increase the score. JaCoCo 0.8.14 supports the
[Java 25 CI runtime](https://www.jacoco.org/jacoco/trunk/doc/changes.html).

Run stress tests:
```bash
./gradlew stressTest -PstressIterations=10000
```

Run JMH benchmarks:
```bash
./gradlew benchmarks:benchmark
```

Local publishing:
```bash
./gradlew publishToMavenLocal
```

### Publishing on JitPack

JitPack reads `jitpack.yml`, selects JDK 25, runs the full build (including tests and
stress checks), and installs the three library modules into its Maven repository.
The bytecode target remains Java 21. No Maven Central or GitHub Packages credentials
are required for this public repository’s JitPack build.

After pushing a version tag, request that version on
[JitPack](https://jitpack.io/#lemadane/java-async-await) and inspect its build log.
Publication is verified by resolving the core and Spring starter artifacts from JitPack.

### Publishing on GitHub Packages

The **Publish GitHub Packages** workflow builds and verifies all three library modules,
then publishes them independently of Maven Central. It runs for version tags (with or
without a `v` prefix), published releases, or a manual run from GitHub Actions. The tag
must match the version in `gradle.properties`. The workflow uses its built-in
`GITHUB_TOKEN` with `packages: write`; no separate publishing secret is required.
A separate consumer then downloads the published Spring starter and its dependencies
and verifies both the core API and Spring Boot auto-configuration.

To install from GitHub Packages, configure authenticated access:

```groovy
repositories {
    mavenCentral()
    maven {
        url = uri("https://maven.pkg.github.com/lemadane/java-async-await")
        credentials {
            username = System.getenv("GITHUB_ACTOR")
            password = System.getenv("GITHUB_TOKEN")
        }
    }
}
dependencies {
    implementation 'com.lemadane.async:java-async-await-library:0.1.0-beta.1'
}
```

For local downloads, set `GITHUB_ACTOR` to your GitHub username and `GITHUB_TOKEN`
to a personal access token (classic) with `read:packages`, as described in the
[GitHub registry documentation](https://docs.github.com/en/packages/working-with-a-github-packages-registry/working-with-the-gradle-registry).
JitPack remains available without credentials.

### Publishing on Maven Central

Central publications use `io.github.lemadane`, the verified namespace used for Jax.
Enable this explicitly with `-PcentralRelease`; all three modules and their internal
dependencies then use that group. Java package names remain `com.lemadane.async.await`.
Ordinary local and GitHub Packages publications use `com.lemadane.async`.

The build uses the same Central publishing plugin and signing configuration as Jax.
Keep `mavenCentralUsername` and `mavenCentralPassword` in your private Gradle user
properties. Local signing uses the GPG configuration there. CI can instead supply
`signingInMemoryKey` and `signingInMemoryKeyPassword` as Gradle properties through
`ORG_GRADLE_PROJECT_` environment variables. Never commit credentials or private keys.

Validate and sign locally before publishing:

```bash
./gradlew --no-configuration-cache -PcentralRelease -PjavaToolchainVersion=25 clean build e2eTest validatePom publishToMavenLocal
python3 scripts/publish-central.py
```

The second command uploads signed artifacts with the deployment name
`lemadane-java-async-await-<version>` and requests automatic publication after
Central validates them. Use `--prepare-only` to inspect the signed bundle without
uploading. Check the returned deployment ID in Central for the publication status.
Published versions cannot be overwritten.
