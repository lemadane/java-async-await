package com.lemadane.concur;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import com.lemadane.concur.internal.VirtualThreadLauncher;

/**
 * Configurable, injectable runtime for launching and awaiting virtual thread tasks.
 *
 * <p>Implements {@link AutoCloseable} to clean up resources if owning a caller-provided executor.
 */
public final class ConcurRuntime
  implements AutoCloseable {

    static final System.Logger LOGGER = System.getLogger(
      ConcurRuntime.class.getName());

    final String threadNamePrefix;
    final ConcurDecorator taskDecorator;
    final Thread.UncaughtExceptionHandler uncaughtExceptionHandler;
    final VirtualThreadLauncher launcher;
    final ExecutorService executorService;
    final boolean ownsExecutor;
    final java.util.Set<Concur<?>> liveTasks =
      java.util.concurrent.ConcurrentHashMap.newKeySet();
    volatile boolean shutdown = false;

    ConcurRuntime(Builder builder) {
        this.threadNamePrefix = builder.threadNamePrefix;
        this.taskDecorator = builder.taskDecorator;
        this.uncaughtExceptionHandler =
          builder.uncaughtExceptionHandler;
        this.launcher = new VirtualThreadLauncher(
          this.threadNamePrefix,
          this.uncaughtExceptionHandler);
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
     * @return a Concur representing the running operation
     * @throws IllegalStateException if the runtime is shut down
     */
    public <T> Concur<T> start(Callable<? extends T> operation) {
        return start(
          null,
          operation);
    }

    /**
     * Submits a named asynchronous operation for immediate execution.
     *
     * @param <T> the result type
     * @param taskName logical name for the task
     * @param operation the operation to execute
     * @return a Concur representing the running operation
     * @throws IllegalStateException if the runtime is shut down
     */
    public <T> Concur<T> start(
      String taskName,
      Callable<? extends T> operation) {
        Concur<T> task = createUnstartedTask(
          taskName,
          operation);
        task.start();
        return task;
    }

    /**
     * Creates a task in the CREATED (unstarted) state.
     *
     * @param <T> the result type
     * @param taskName logical name for the task
     * @param operation the operation to execute
     * @return an unstarted Concur representing the operation
     * @throws IllegalStateException if the runtime is shut down
     */
    public <T> Concur<T> createUnstartedTask(
      String taskName,
      Callable<? extends T> operation) {
        ensureNotShutdown();
        Objects.requireNonNull(
          operation,
          "operation");

        final class OperationRunner
          implements Runnable {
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
        Objects.requireNonNull(
          decoratedRunnable,
          "ConcurDecorator returned a null Runnable");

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

        Concur<T> task;
        if (executorService != null) {
            java.util.function.Function<Concur<T>, Runnable> startActionFactory = (t) -> () -> {
                registerTask(t);
                executorService.execute(
                  () -> runOnVirtualThread(t));
            };
            task = new Concur<>(
              taskName,
              callable,
              startActionFactory);
        } else {
            java.util.function.Function<Concur<T>, Runnable> startActionFactory = (t) -> {
                Thread thread = launcher.createUnstarted(
                  taskName,
                  t.futureTask());
                t.setExecutingThread(thread);
                return () -> {
                    registerTask(t);
                    thread.start();
                };
            };
            task = new Concur<>(
              taskName,
              callable,
              startActionFactory);
        }
        task.onComplete(
          () -> liveTasks.remove(task));
        return task;
    }

    private void runOnVirtualThread(Concur<?> task) {
        if (Thread.currentThread()
            .isVirtual()) {
            task.setExecutingThread(
              Thread.currentThread());
            task.futureTask()
              .run();
            return;
        }

        // Keep the executor slot occupied until the runner exits, preserving
        // the custom executor's concurrency limit as well as its queueing.
        Thread thread;
        try {
            thread = launcher.createUnstarted(
              task.name(),
              task.futureTask());
            task.setExecutingThread(thread);
            thread.start();
        } catch (RuntimeException | Error failure) {
            task.futureTask()
              .fail(failure);
            task.abandonRunner();
            throw failure;
        }
        boolean interrupted = false;
        while (thread.isAlive()) {
            try {
                thread.join();
            } catch (InterruptedException e) {
                interrupted = true;
                task.cancel(true);
            }
        }
        if (interrupted) {
            Thread.currentThread()
              .interrupt();
        }
    }

    /**
     * Creates a runnable task in the CREATED (unstarted) state.
     *
     * @param taskName logical name for the task
     * @param operation the operation to execute
     * @return an unstarted Concur representing the operation
     * @throws IllegalStateException if the runtime is shut down
     */
    public Concur<Void> createUnstartedTask(
      String taskName,
      Runnable operation) {
        Objects.requireNonNull(
          operation,
          "operation");
        return createUnstartedTask(
          taskName,
          () -> {
              operation.run();
              return null;
          });
    }

    static void throwException(Throwable t)
      throws Exception {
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
     * @return a Concur representing the running operation
     * @throws IllegalStateException if the runtime is shut down
     */
    public Concur<Void> start(Runnable operation) {
        return start(
          null,
          operation);
    }

    /**
     * Submits a named runnable operation for immediate execution.
     *
     * @param taskName logical name for the task
     * @param operation the operation to execute
     * @return a Concur representing the running operation
     * @throws IllegalStateException if the runtime is shut down
     */
    public Concur<Void> start(
      String taskName,
      Runnable operation) {
        Objects.requireNonNull(
          operation,
          "operation");
        return start(
          taskName,
          () -> {
              operation.run();
              return null;
          });
    }

    /**
     * Creates a new structured {@link ConcurScope} bound to this runtime.
     *
     * @return a new ConcurScope
     */
    public ConcurScope scope() {
        return new ConcurScope(this);
    }

    /**
     * Runs an operation in an automatically closed scope using this runtime's configuration.
     * @param <T> result type
     * @param operation scoped operation
     * @return the operation result
     */
    public <T> T scoped(ScopedOperation<T> operation) {
        Objects.requireNonNull(
          operation,
          "operation");
        try (ConcurScope scope = scope()) {
            return operation.run(scope);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Exception e) {
            throw new ConcurExecutionException(e);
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
        for (Concur<?> task : liveTasks) {
            if (!task.isDone()) {
                task.cancel(true);
            }
        }
        if (ownsExecutor && executorService != null) {
            executorService.shutdown();
            try {
                if (!executorService.awaitTermination(
                  5,
                  TimeUnit.SECONDS)) {
                    executorService.shutdownNow();
                    abandonDiscardedRunners();
                }
            } catch (InterruptedException e) {
                executorService.shutdownNow();
                abandonDiscardedRunners();
                Thread.currentThread()
                  .interrupt();
            }
        }
    }

    /**
     * Cancel live tasks and mark never-started runners as terminated so scope
     * close and awaiters cannot hang on wrappers discarded by shutdownNow().
     */
    void abandonDiscardedRunners() {
        for (Concur<?> task : liveTasks) {
            if (!task.isDone()) {
                task.cancel(true);
            }
            if (!task.isRunnerStarted()) {
                task.abandonRunner();
            }
        }
    }

    void registerTask(Concur<?> task) {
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
            throw new IllegalStateException(
              "ConcurRuntime is shut down");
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
    public <T> List<T> all(
      Collection<? extends Concur<? extends T>> tasks) {
        if (tasks == null) {
            throw new IllegalArgumentException(
              "Tasks collection cannot be null");
        }
        if (tasks.isEmpty()) {
            return java.util.Collections.emptyList();
        }
        requireNonNullElements(tasks);

        CountDownLatch latch = new CountDownLatch(
          tasks.size());
        java.util.concurrent.atomic.AtomicReference<Throwable> failure =
          new java.util.concurrent.atomic.AtomicReference<>();

        for (Concur<? extends T> task : tasks) {
            task.onComplete(
              () -> {
                  Concur.State state = task.lifecycleState();
                  if (state == Concur.State.FAILED) {
                      try {
                          task.awaitOutcome();
                      } catch (Throwable t) {
                          if (failure.compareAndSet(
                            null,
                            t)) {
                              for (Concur<? extends T> other : tasks) {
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
                  } else if (state == Concur.State.CANCELLED) {
                      java.util.concurrent.CancellationException ce
                        = new java.util.concurrent.CancellationException(
                          "Concur " + task.name() + " was cancelled");
                      if (failure.compareAndSet(
                        null,
                        ce)) {
                          for (Concur<? extends T> other : tasks) {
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
            Thread.currentThread()
              .interrupt();
            throw new ConcurInterruptedException(
              "Awaiting thread was interrupted",
              e);
        }

        Throwable t = failure.get();
        if (t != null) {
            if (t instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            if (t instanceof Error error) {
                throw error;
            }
            throw new ConcurExecutionException(t);
        }

        List<T> results = new java.util.ArrayList<>(
          tasks.size());
        for (Concur<? extends T> task : tasks) {
            results.add(
              task.awaitOutcome());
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
    public <T> T any(Collection<? extends Concur<? extends T>> tasks) {
        if (tasks == null || tasks.isEmpty()) {
            throw new IllegalArgumentException(
              "Tasks collection cannot be null or empty");
        }
        requireNonNullElements(tasks);

        CountDownLatch latch = new CountDownLatch(
          tasks.size());
        java.util.concurrent.atomic.AtomicReference<T> successValue =
          new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicBoolean hasSuccess =
          new java.util.concurrent.atomic.AtomicBoolean(false);
        java.util.List<Throwable> failures
          = java.util.Collections.synchronizedList(
            new java.util.ArrayList<>());

        for (Concur<? extends T> task : tasks) {
            task.onComplete(
              () -> {
                  Concur.State state = task.lifecycleState();
                  if (state == Concur.State.SUCCESS) {
                      try {
                          T value = task.awaitOutcome();
                          if (hasSuccess.compareAndSet(
                            false,
                            true)) {
                              successValue.set(value);
                              for (Concur<? extends T> other : tasks) {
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
                          task.awaitOutcome();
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
            Thread.currentThread()
              .interrupt();
            throw new ConcurInterruptedException(
              "Awaiting thread was interrupted",
              e);
        }

        if (hasSuccess.get()) {
            return successValue.get();
        }

        throw new AggregateException(
          "All tasks failed",
          failures);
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
    public <T> T race(
      Collection<? extends Concur<? extends T>> tasks) {
        if (tasks == null || tasks.isEmpty()) {
            throw new IllegalArgumentException(
              "Tasks collection cannot be null or empty");
        }
        requireNonNullElements(tasks);

        CountDownLatch latch = new CountDownLatch(1);
        java.util.concurrent.atomic.AtomicReference<Concur<? extends T>> firstCompleted =
          new java.util.concurrent.atomic.AtomicReference<>();

        for (Concur<? extends T> task : tasks) {
            task.onComplete(
              () -> {
                  if (firstCompleted.compareAndSet(
                    null,
                    task)) {
                      for (Concur<? extends T> other : tasks) {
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
            Thread.currentThread()
              .interrupt();
            throw new ConcurInterruptedException(
              "Awaiting thread was interrupted",
              e);
        }

        Concur<? extends T> completed = firstCompleted.get();
        return completed.awaitOutcome();
    }

    /**
     * Awaits all task outcomes without rethrowing task failures (wait interruption still throws),
     * returning an immutable snapshot of the task handles in input iteration order.
     *
     * @param <T> the task result type
     * @param tasks the tasks collection
     * @return an immutable snapshot of settled task handles
     */
    public <T> Collection<Concur<? extends T>> allSettled(
      Collection<? extends Concur<? extends T>> tasks) {
        if (tasks == null) {
            throw new IllegalArgumentException(
              "Tasks collection cannot be null");
        }
        if (tasks.isEmpty()) {
            return java.util.Collections.emptyList();
        }
        requireNonNullElements(tasks);

        CountDownLatch latch = new CountDownLatch(
          tasks.size());

        for (Concur<? extends T> task : tasks) {
            task.onComplete(latch::countDown);
        }

        try {
            latch.await();
        } catch (InterruptedException e) {
            cancelAll(tasks);
            Thread.currentThread()
              .interrupt();
            throw new ConcurInterruptedException(
              "Awaiting thread was interrupted",
              e);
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
    public <T> List<ConcurOutcome<T>> settledResults(
      Collection<? extends Concur<? extends T>> tasks) {
        Collection<Concur<? extends T>> settled = allSettled(tasks);
        List<ConcurOutcome<T>> outcomes = new java.util.ArrayList<>(
          settled.size());
        for (Concur<? extends T> task : settled) {
            outcomes.add(
              switch (task.state()) {
                  case SUCCESS -> new ConcurOutcome.Success<>(
                    task.resultNow());
                  case FAILED -> new ConcurOutcome.Failure<>(
                    task.exceptionNow());
                  case CANCELLED -> new ConcurOutcome.Cancelled<>();
                  case RUNNING -> throw new IllegalStateException(
                    "Task has not settled");
              });
        }
        return List.copyOf(outcomes);
    }

    static void cancelAll(Collection<? extends Concur<?>> tasks) {
        for (Concur<?> task : tasks) {
            if (!task.isDone()) {
                task.cancel(true);
            }
        }
    }

    static void requireNonNullElements(
      Collection<? extends Concur<?>> tasks) {
        for (Concur<?> task : tasks) {
            Objects.requireNonNull(
              task,
              "Tasks collection must not contain null elements");
        }
    }

    /**
     * Builder for configuring and creating an {@link ConcurRuntime}.
     */
    public static final class Builder {
        String threadNamePrefix = "java-concur-";
        ConcurDecorator taskDecorator = ConcurDecorator.identity();
        Thread.UncaughtExceptionHandler uncaughtExceptionHandler =
          (t, e) ->
        LOGGER.log(
          System.Logger.Level.ERROR,
          "Uncaught exception in concurrent task thread '" + t.getName() + "'",
          e);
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
            this.threadNamePrefix = Objects.requireNonNull(
              prefix,
              "threadNamePrefix");
            return this;
        }

        /**
         * Sets the task decorator for thread context propagation.
         *
         * @param decorator the decorator
         * @return this builder
         */
        public Builder taskDecorator(ConcurDecorator decorator) {
            this.taskDecorator = Objects.requireNonNull(
              decorator,
              "decorator");
            return this;
        }

        /**
         * Sets the handler for uncaught thread infrastructure failures in the default launcher.
         * Ordinary task/decorator failures are captured by the future and reported by await/get;
         * they do not reach this handler. This also applies to virtual threads launched
         * for platform-thread executors. Executors supplying virtual threads control
         * their own thread handlers.
         *
         * @param handler the handler
         * @return this builder
         */
        public Builder uncaughtExceptionHandler(
          Thread.UncaughtExceptionHandler handler) {
            this.uncaughtExceptionHandler = Objects.requireNonNull(
              handler,
              "uncaughtExceptionHandler");
            return this;
        }

        /**
         * Configures a custom ExecutorService for scheduling tasks.
         * Tasks always execute on virtual threads. If an executor uses platform
         * threads, each worker starts a virtual thread and waits for it to finish,
         * preserving the executor's queueing and concurrency limits. Interrupting
         * a waiting worker cancels the task; interruption remains cooperative.
         *
         * @param executorService the custom executor service
         * @param ownsExecutor whether this runtime owns the executor service and should close it when shut down
         * @return this builder
         */
        public Builder executorService(
          ExecutorService executorService,
          boolean ownsExecutor) {
            this.executorService = executorService;
            this.ownsExecutor = ownsExecutor;
            return this;
        }

        /**
         * Builds an immutable {@link ConcurRuntime}.
         *
         * @return a new ConcurRuntime instance
         */
        public ConcurRuntime build() {
            return new ConcurRuntime(this);
        }
    }
}
