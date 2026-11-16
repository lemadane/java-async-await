package vt.async.await;

import vt.async.await.internal.VirtualThreadLauncher;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Configurable, injectable runtime for launching and awaiting virtual thread tasks.
 *
 * <p>Implements {@link AutoCloseable} to clean up resources if owning a caller-provided executor.
 */
public final class AsyncRuntime implements AutoCloseable {

    static final System.Logger LOGGER = System.getLogger(AsyncRuntime.class.getName());

    final String threadNamePrefix;
    final AsyncDecorator taskDecorator;
    final Thread.UncaughtExceptionHandler uncaughtExceptionHandler;
    final VirtualThreadLauncher launcher;
    final ExecutorService executorService;
    final boolean ownsExecutor;
    final java.util.Set<Async<?>> liveTasks = java.util.concurrent.ConcurrentHashMap.newKeySet();
    volatile boolean shutdown = false;

    AsyncRuntime(Builder builder) {
        this.threadNamePrefix = builder.threadNamePrefix;
        this.taskDecorator = builder.taskDecorator;
        this.uncaughtExceptionHandler = builder.uncaughtExceptionHandler;
        this.launcher = new VirtualThreadLauncher(this.threadNamePrefix, this.uncaughtExceptionHandler);
        this.executorService = builder.executorService;
        this.ownsExecutor = builder.ownsExecutor;
    }

    /**
     * Creates a new runtime builder.
     *
     * @return a new Builder instance
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Submits an asynchronous operation for immediate execution.
     *
     * @param <T> the result type
     * @param operation the operation to execute
     * @return a Async representing the running operation
     * @throws IllegalStateException if the runtime is shut down
     */
    public <T> Async<T> async(Callable<? extends T> operation) {
        return async(null, operation);
    }

    /**
     * Submits a named asynchronous operation for immediate execution.
     *
     * @param <T> the result type
     * @param taskName logical name for the task
     * @param operation the operation to execute
     * @return a Async representing the running operation
     * @throws IllegalStateException if the runtime is shut down
     */
    public <T> Async<T> async(String taskName, Callable<? extends T> operation) {
        Async<T> task = createUnstartedTask(taskName, operation);
        task.start();
        return task;
    }

    /**
     * Creates a task in the CREATED (unstarted) state.
     *
     * @param <T> the result type
     * @param taskName logical name for the task
     * @param operation the operation to execute
     * @return an unstarted Async representing the operation
     * @throws IllegalStateException if the runtime is shut down
     */
    public <T> Async<T> createUnstartedTask(String taskName, Callable<? extends T> operation) {
        ensureNotShutdown();
        Objects.requireNonNull(operation, "operation");

        final class OperationRunner implements Runnable {
            T value;
            Throwable exception;

            @Override
            public void run() {
                try {
                    value = operation.call();
                } catch (Throwable t) {
                    exception = t;
                }
            }
        }

        OperationRunner runner = new OperationRunner();
        Runnable decoratedRunnable = taskDecorator.decorate(runner);
        Objects.requireNonNull(decoratedRunnable, "AsyncDecorator returned a null Runnable");

        Callable<T> callable = () -> {
            Throwable setupOrCleanupException = null;
            try {
                decoratedRunnable.run();
            } catch (Throwable t) {
                setupOrCleanupException = t;
            }

            Throwable userException = runner.exception;

            if (userException != null && setupOrCleanupException != null) {
                userException.addSuppressed(setupOrCleanupException);
                throwException(userException);
            } else if (userException != null) {
                throwException(userException);
            } else if (setupOrCleanupException != null) {
                throwException(setupOrCleanupException);
            }

            return runner.value;
        };

        Async<T> task;
        if (executorService != null) {
            java.util.function.Function<Async<T>, Runnable> startActionFactory = (t) -> () -> {
                registerTask(t);
                executorService.execute(() -> {
                    t.setExecutingThread(Thread.currentThread());
                    t.futureTask().run();
                });
            };
            task = new Async<>(taskName, callable, startActionFactory);
        } else {
            java.util.function.Function<Async<T>, Runnable> startActionFactory = (t) -> {
                Thread thread = launcher.createUnstarted(taskName, t.futureTask());
                t.setExecutingThread(thread);
                return () -> {
                    registerTask(t);
                    thread.start();
                };
            };
            task = new Async<>(taskName, callable, startActionFactory);
        }
        task.onComplete(() -> liveTasks.remove(task));
        return task;
    }

    /**
     * Creates a runnable task in the CREATED (unstarted) state.
     *
     * @param taskName logical name for the task
     * @param operation the operation to execute
     * @return an unstarted Async representing the operation
     * @throws IllegalStateException if the runtime is shut down
     */
    public Async<Void> createUnstartedTask(String taskName, Runnable operation) {
        Objects.requireNonNull(operation, "operation");
        return createUnstartedTask(taskName, () -> {
            operation.run();
            return null;
        });
    }

    static void throwException(Throwable t) throws Exception {
        if (t instanceof Exception ex) {
            throw ex;
        }
        if (t instanceof Error err) {
            throw err;
        }
        throw new RuntimeException(t);
    }

    /**
     * Submits a runnable operation for immediate execution.
     *
     * @param operation the operation to execute
     * @return a Async representing the running operation
     * @throws IllegalStateException if the runtime is shut down
     */
    public Async<Void> async(Runnable operation) {
        return async(null, operation);
    }

    /**
     * Submits a named runnable operation for immediate execution.
     *
     * @param taskName logical name for the task
     * @param operation the operation to execute
     * @return a Async representing the running operation
     * @throws IllegalStateException if the runtime is shut down
     */
    public Async<Void> async(String taskName, Runnable operation) {
        Objects.requireNonNull(operation, "operation");
        return async(taskName, () -> {
            operation.run();
            return null;
        });
    }

    /**
     * Awaits completion of the given task.
     *
     * @param <T> the result type
     * @param task the task to await
     * @return the result of the task
     */
    public <T> T await(Async<T> task) {
        Objects.requireNonNull(task, "task");
        return task.await();
    }

    /**
     * Awaits completion of the given task up to the specified timeout.
     *
     * @param <T> the result type
     * @param task the task to await
     * @param timeout maximum duration to wait
     * @return the result of the task
     */
    public <T> T await(Async<T> task, Duration timeout) {
        Objects.requireNonNull(task, "task");
        return task.await(timeout);
    }

    /**
     * Awaits completion of the given task up to the specified timeout, and cancels the task if it times out.
     *
     * @param <T> the result type
     * @param task the task to await
     * @param timeout maximum duration to wait
     * @return the result of the task
     */
    public <T> T awaitAndCancel(Async<T> task, Duration timeout) {
        Objects.requireNonNull(task, "task");
        try {
            return await(task, timeout);
        } catch (AsyncTimeoutException e) {
            task.cancel(true);
            throw e;
        }
    }

    /**
     * Creates a new structured {@link AsyncScope} bound to this runtime.
     *
     * @return a new AsyncScope
     */
    public AsyncScope scope() {
        return new AsyncScope(this);
    }

    /**
     * Runs an operation in an automatically closed scope using this runtime's configuration.
     * @param <T> result type
     * @param operation scoped operation
     * @return the operation result
     */
    public <T> T scoped(ScopedOperation<T> operation) {
        Objects.requireNonNull(operation, "operation");
        try (AsyncScope scope = scope()) {
            return operation.run(scope);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Exception e) {
            throw new AsyncExecutionException(e);
        }
    }

    /**
     * Returns whether the runtime is shut down.
     *
     * @return {@code true} if shut down
     */
    public boolean isShutdown() {
        return shutdown;
    }

    /**
     * Shuts down this runtime.
     *
     * <p>Any tasks still in flight are cancelled (interrupted) so that their
     * awaiters unblock; tasks queued on an owned executor but never started are
     * cancelled as well, even if {@code shutdownNow()} discards their runners.
     * Cancellation is cooperative: a task that ignores interruption may keep
     * running after close returns.
     */
    @Override
    public void close() {
        shutdown = true;
        for (Async<?> task : liveTasks) {
            if (!task.isDone()) {
                task.cancel(true);
            }
        }
        if (ownsExecutor && executorService != null) {
            executorService.shutdown();
            try {
                if (!executorService.awaitTermination(5, TimeUnit.SECONDS)) {
                    executorService.shutdownNow();
                    abandonDiscardedRunners();
                }
            } catch (InterruptedException e) {
                executorService.shutdownNow();
                abandonDiscardedRunners();
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * Cancel live tasks and mark never-started runners as terminated so scope
     * close and awaiters cannot hang on wrappers discarded by shutdownNow().
     */
    void abandonDiscardedRunners() {
        for (Async<?> task : liveTasks) {
            if (!task.isDone()) {
                task.cancel(true);
            }
            if (!task.isRunnerStarted()) {
                task.abandonRunner();
            }
        }
    }

    void registerTask(Async<?> task) {
        liveTasks.add(task);
        try {
            ensureNotShutdown();
        } catch (RuntimeException e) {
            liveTasks.remove(task);
            throw e;
        }
        // Cancellation may have published completion before registration.
        if (task.isDone()) {
            liveTasks.remove(task);
        }
    }

    void ensureNotShutdown() {
        if (shutdown) {
            throw new IllegalStateException("AsyncRuntime is shut down");
        }
    }

    /**
     * Awaits all tasks. If any task fails or is cancelled, it immediately fails-fast
     * and cancels all other tasks in the collection.
     *
     * <p>This operation assumes ownership of its inputs. Cancellation affects every
     * consumer of a shared task. Interruption of the awaiting thread cancels all inputs.
     *
     * @param <T> the task result type
     * @param tasks the tasks collection
     * @return the list of results in the same order as the inputs
     */
    public <T> List<T> all(Collection<? extends Async<? extends T>> tasks) {
        if (tasks == null) {
            throw new IllegalArgumentException("Tasks collection cannot be null");
        }
        if (tasks.isEmpty()) {
            return java.util.Collections.emptyList();
        }
        requireNonNullElements(tasks);

        CountDownLatch latch = new CountDownLatch(tasks.size());
        java.util.concurrent.atomic.AtomicReference<Throwable> failure = new java.util.concurrent.atomic.AtomicReference<>();

        for (Async<? extends T> task : tasks) {
            task.onComplete(() -> {
                Async.State state = task.lifecycleState();
                if (state == Async.State.FAILED) {
                    try {
                        task.await();
                    } catch (Throwable t) {
                        if (failure.compareAndSet(null, t)) {
                            for (Async<? extends T> other : tasks) {
                                if (other != task) {
                                    other.cancel(true);
                                }
                            }
                            long count = latch.getCount();
                            for (long i = 0; i < count; i++) {
                                latch.countDown();
                            }
                        }
                    }
                } else if (state == Async.State.CANCELLED) {
                    java.util.concurrent.CancellationException ce = new java.util.concurrent.CancellationException("Async " + task.name() + " was cancelled");
                    if (failure.compareAndSet(null, ce)) {
                        for (Async<? extends T> other : tasks) {
                            if (other != task) {
                                other.cancel(true);
                            }
                        }
                        long count = latch.getCount();
                        for (long i = 0; i < count; i++) {
                            latch.countDown();
                        }
                    }
                } else {
                    latch.countDown();
                }
            });
        }

        try {
            latch.await();
        } catch (InterruptedException e) {
            cancelAll(tasks);
            Thread.currentThread().interrupt();
            throw new AsyncInterruptedException("Awaiting thread was interrupted", e);
        }

        Throwable t = failure.get();
        if (t != null) {
            if (t instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            if (t instanceof Error error) {
                throw error;
            }
            throw new AsyncExecutionException(t);
        }

        List<T> results = new java.util.ArrayList<>(tasks.size());
        for (Async<? extends T> task : tasks) {
            results.add(task.await());
        }
        return results;
    }

    /**
     * Returns the result of the first task that succeeds and cancels the remaining tasks. If all tasks fail,
     * throws an {@link AggregateException} containing all failures.
     *
     * <p>This operation assumes ownership of its inputs. Cancellation affects every
     * consumer of a shared task. Interruption of the awaiting thread cancels all inputs.
     *
     * @param <T> the task result type
     * @param tasks the tasks collection
     * @return the first successful result
     */
    public <T> T any(Collection<? extends Async<? extends T>> tasks) {
        if (tasks == null || tasks.isEmpty()) {
            throw new IllegalArgumentException("Tasks collection cannot be null or empty");
        }
        requireNonNullElements(tasks);

        CountDownLatch latch = new CountDownLatch(tasks.size());
        java.util.concurrent.atomic.AtomicReference<T> successValue = new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicBoolean hasSuccess = new java.util.concurrent.atomic.AtomicBoolean(false);
        java.util.List<Throwable> failures = java.util.Collections.synchronizedList(new java.util.ArrayList<>());

        for (Async<? extends T> task : tasks) {
            task.onComplete(() -> {
                Async.State state = task.lifecycleState();
                if (state == Async.State.SUCCESS) {
                    try {
                        T value = task.await();
                        if (hasSuccess.compareAndSet(false, true)) {
                            successValue.set(value);
                            for (Async<? extends T> other : tasks) {
                                if (other != task) {
                                    other.cancel(true);
                                }
                            }
                            long count = latch.getCount();
                            for (long i = 0; i < count; i++) {
                                latch.countDown();
                            }
                        }
                    } catch (Throwable t) {
                        failures.add(t);
                        latch.countDown();
                    }
                } else {
                    try {
                        task.await();
                    } catch (Throwable t) {
                        failures.add(t);
                    }
                    latch.countDown();
                }
            });
        }

        try {
            latch.await();
        } catch (InterruptedException e) {
            cancelAll(tasks);
            Thread.currentThread().interrupt();
            throw new AsyncInterruptedException("Awaiting thread was interrupted", e);
        }

        if (hasSuccess.get()) {
            return successValue.get();
        }

        throw new AggregateException("All tasks failed", failures);
    }

    /**
     * Returns the result/exception of the first task that completes (succeeds,
     * fails, or cancels), and cancels all other tasks.
     *
     * <p>This operation assumes ownership of its inputs. Cancellation affects every
     * consumer of a shared task. Interruption of the awaiting thread cancels all inputs.
     *
     * @param <T> the task result type
     * @param tasks the tasks collection
     * @return the result of the first completed task
     */
    public <T> T race(Collection<? extends Async<? extends T>> tasks) {
        if (tasks == null || tasks.isEmpty()) {
            throw new IllegalArgumentException("Tasks collection cannot be null or empty");
        }
        requireNonNullElements(tasks);

        CountDownLatch latch = new CountDownLatch(1);
        java.util.concurrent.atomic.AtomicReference<Async<? extends T>> firstCompleted = new java.util.concurrent.atomic.AtomicReference<>();

        for (Async<? extends T> task : tasks) {
            task.onComplete(() -> {
                if (firstCompleted.compareAndSet(null, task)) {
                    for (Async<? extends T> other : tasks) {
                        if (other != task) {
                            other.cancel(true);
                        }
                    }
                    latch.countDown();
                }
            });
        }

        try {
            latch.await();
        } catch (InterruptedException e) {
            cancelAll(tasks);
            Thread.currentThread().interrupt();
            throw new AsyncInterruptedException("Awaiting thread was interrupted", e);
        }

        Async<? extends T> completed = firstCompleted.get();
        return completed.await();
    }

    /**
     * Awaits all task outcomes without rethrowing task failures (wait interruption still throws),
     * returning an immutable snapshot of the task handles in input iteration order.
     *
     * @param <T> the task result type
     * @param tasks the tasks collection
     * @return an immutable snapshot of settled task handles
     */
    public <T> Collection<Async<? extends T>> allSettled(Collection<? extends Async<? extends T>> tasks) {
        if (tasks == null) {
            throw new IllegalArgumentException("Tasks collection cannot be null");
        }
        if (tasks.isEmpty()) {
            return java.util.Collections.emptyList();
        }
        requireNonNullElements(tasks);

        CountDownLatch latch = new CountDownLatch(tasks.size());

        for (Async<? extends T> task : tasks) {
            task.onComplete(latch::countDown);
        }

        try {
            latch.await();
        } catch (InterruptedException e) {
            cancelAll(tasks);
            Thread.currentThread().interrupt();
            throw new AsyncInterruptedException("Awaiting thread was interrupted", e);
        }

        return List.copyOf(tasks);
    }

    /**
     * Awaits settlement and returns immutable outcome snapshots in input iteration order.
     * Task failures are values; interruption cancels the inputs and throws.
     * @param <T> result type
     * @param tasks tasks owned by this operation
     * @return immutable success, failure, or cancellation outcomes
     */
    public <T> List<AsyncOutcome<T>> settledResults(Collection<? extends Async<? extends T>> tasks) {
        Collection<Async<? extends T>> settled = allSettled(tasks);
        List<AsyncOutcome<T>> outcomes = new java.util.ArrayList<>(settled.size());
        for (Async<? extends T> task : settled) {
            outcomes.add(switch (task.state()) {
                case SUCCESS -> new AsyncOutcome.Success<>(task.resultNow());
                case FAILED -> new AsyncOutcome.Failure<>(task.exceptionNow());
                case CANCELLED -> new AsyncOutcome.Cancelled<>();
                case RUNNING -> throw new IllegalStateException("Task has not settled");
            });
        }
        return List.copyOf(outcomes);
    }

    static void cancelAll(Collection<? extends Async<?>> tasks) {
        for (Async<?> task : tasks) {
            if (!task.isDone()) {
                task.cancel(true);
            }
        }
    }

    static void requireNonNullElements(Collection<? extends Async<?>> tasks) {
        for (Async<?> task : tasks) {
            Objects.requireNonNull(task, "Tasks collection must not contain null elements");
        }
    }



    /**
     * Builder for configuring and creating an {@link AsyncRuntime}.
     */
    public static final class Builder {
        String threadNamePrefix = "vt-task-";
        AsyncDecorator taskDecorator = AsyncDecorator.identity();
        Thread.UncaughtExceptionHandler uncaughtExceptionHandler = (t, e) ->
                LOGGER.log(System.Logger.Level.ERROR,
                        "Uncaught exception in async task thread '" + t.getName() + "'", e);
        ExecutorService executorService;
        boolean ownsExecutor = false;

        Builder() {
        }

        /**
         * Sets the thread name prefix for virtual threads started by this runtime.
         *
         * @param prefix the prefix
         * @return this builder
         */
        public Builder threadNamePrefix(String prefix) {
            this.threadNamePrefix = Objects.requireNonNull(prefix, "threadNamePrefix");
            return this;
        }

        /**
         * Sets the task decorator for thread context propagation.
         *
         * @param decorator the decorator
         * @return this builder
         */
        public Builder taskDecorator(AsyncDecorator decorator) {
            this.taskDecorator = Objects.requireNonNull(decorator, "decorator");
            return this;
        }

        /**
         * Sets the handler for uncaught thread infrastructure failures in the default launcher.
         * Ordinary task/decorator failures are captured by the future and reported by await/get;
         * they do not reach this handler. A custom executor controls its own thread handlers.
         *
         * @param handler the handler
         * @return this builder
         */
        public Builder uncaughtExceptionHandler(Thread.UncaughtExceptionHandler handler) {
            this.uncaughtExceptionHandler = Objects.requireNonNull(handler, "uncaughtExceptionHandler");
            return this;
        }

        /**
         * Configures a custom ExecutorService for running tasks.
         *
         * @param executorService the custom executor service
         * @param ownsExecutor whether this runtime owns the executor service and should close it when shut down
         * @return this builder
         */
        public Builder executorService(ExecutorService executorService, boolean ownsExecutor) {
            this.executorService = executorService;
            this.ownsExecutor = ownsExecutor;
            return this;
        }

        /**
         * Builds an immutable {@link AsyncRuntime}.
         *
         * @return a new AsyncRuntime instance
         */
        public AsyncRuntime build() {
            return new AsyncRuntime(this);
        }
    }
}
