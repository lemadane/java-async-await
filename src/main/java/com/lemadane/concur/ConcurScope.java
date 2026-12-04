package com.lemadane.concur;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Structured scope for managing child task lifetimes without preview APIs.
 *
 * <p>Ensures thread-safe registration and idempotent cleanup of tasks.
 */
public final class ConcurScope
  implements AutoCloseable {

    enum ScopeState {
        OPEN,
        CLOSING,
        CLOSED
    }

    static final java.util.concurrent.atomic.AtomicLong scopeSequence =
      new java.util.concurrent.atomic.AtomicLong(0);
    final long id = scopeSequence.incrementAndGet();
    final ConcurRuntime runtime;
    final Set<Concur<?>> tasks = ConcurrentHashMap.newKeySet();
    final Set<Concur<?>> observedTasks =
      ConcurrentHashMap.newKeySet();
    final ReentrantLock lock = new ReentrantLock();
    final java.util.concurrent.CountDownLatch closeLatch =
      new java.util.concurrent.CountDownLatch(1);
    ScopeState state = ScopeState.OPEN;

    ConcurScope(ConcurRuntime runtime) {
        this.runtime = Objects.requireNonNull(
          runtime,
          "runtime");
    }

    /**
     * Submits a callable task bound to this scope.
     *
     * @param <T> the result type
     * @param operation the operation
     * @return the created Concur
     * @throws IllegalStateException if scope is closed or closing
     */
    public <T> Concur<T> start(Callable<? extends T> operation) {
        return start(
          null,
          operation);
    }

    /**
     * Submits a named callable task bound to this scope.
     *
     * @param <T> the result type
     * @param taskName logical task name
     * @param operation the operation
     * @return the created Concur
     * @throws IllegalStateException if scope is closed or closing
     */
    public <T> Concur<T> start(
      String taskName,
      Callable<? extends T> operation) {
        Objects.requireNonNull(
          operation,
          "operation");
        Concur<T> task;
        lock.lock();
        try {
            if (state != ScopeState.OPEN) {
                throw new IllegalStateException(
                  "ConcurScope is not open (state: " + state + ")");
            }
            task = runtime.createUnstartedTask(
              taskName,
              operation);
            task.setOwnerScopeId(this.id);
            task.ownerScope = this;
            tasks.add(task);
        } finally {
            lock.unlock();
        }

        try {
            task.start();
        } catch (Throwable t) {
            lock.lock();
            try {
                tasks.remove(task);
            } finally {
                lock.unlock();
            }
            throw t;
        }
        return task;
    }

    /**
     * Submits a runnable task bound to this scope.
     *
     * @param operation the operation
     * @return the created Concur
     * @throws IllegalStateException if scope is closed or closing
     */
    public Concur<Void> start(Runnable operation) {
        return start(
          null,
          operation);
    }

    /**
     * Submits a named runnable task bound to this scope.
     *
     * @param taskName logical task name
     * @param operation the operation
     * @return the created Concur
     * @throws IllegalStateException if scope is closed or closing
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

    <T> T observeAwait(
      Concur<T> task,
      java.util.function.Supplier<T> awaiter) {
        try {
            T result = awaiter.get();
            observedTasks.add(task);
            return result;
        } catch (RuntimeException | Error e) {
            // A waiting-thread timeout/interruption does not consume a task failure.
            if (task.state() == java.util.concurrent.Future.State.FAILED) {
                Throwable cause = task.exceptionNow();
                if (e == cause || (e instanceof ConcurExecutionException && e.getCause() == cause)) {
                    observedTasks.add(task);
                }
            } else if (task.isCancelled() && e instanceof CancellationException) {
                observedTasks.add(task);
            }
            throw e;
        } finally {
            if (observedTasks.contains(task) && task.runnerTerminated.getCount() == 0) {
                tasks.remove(task);
                observedTasks.remove(task);
                task.ownerScope = null;
            }
        }
    }

    /**
     * Cancels all unfinished child tasks registered with this scope.
     */
    public void cancel() {
        for (Concur<?> task : tasks) {
            if (!task.isDone()) {
                task.cancel(true);
            }
        }
    }

    /**
     * Returns whether this scope is closed.
     *
     * @return {@code true} if closed
     */
    public boolean isClosed() {
        lock.lock();
        try {
            return state == ScopeState.CLOSED;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Closes this scope, cancelling all unfinished child tasks and waiting for
     * their runners to actually terminate before returning. Outcomes consumed through
     * instance awaits and this scope's combinators are not reported again; unfinished runners
     * remain owned until cleanup completes. Unobserved child failures are still reported.
     *
     * <p>Cancellation is cooperative: a child that ignores interruption keeps
     * {@code close()} blocked until it finishes. Concurrent callers wait for the
     * first close to complete. If {@code close()} is invoked from within one of
     * the scope's own tasks, that task is not awaited (to avoid self-deadlock)
     * and may still be running when the scope reports closed.
     */
    @Override
    public void close() {
        Set<Concur<?>> tasksToCancel = null;
        boolean waitForClose = false;
        lock.lock();
        try {
            if (state == ScopeState.CLOSED) {
                return;
            }
            if (state == ScopeState.CLOSING) {
                waitForClose = true;
            } else {
                state = ScopeState.CLOSING;
                tasksToCancel = new HashSet<>(tasks);
            }
        } finally {
            lock.unlock();
        }

        if (waitForClose) {
            // A child task racing a concurrent close() must not wait for itself.
            for (Concur<?> task : tasks) {
                if (task.executingThread() == Thread.currentThread()) {
                    return;
                }
            }
            try {
                closeLatch.await();
            } catch (InterruptedException e) {
                throw com.lemadane.concur.internal.ExceptionSupport.handleInterrupted(
                  e);
            }
            return;
        }

        Throwable primaryException = null;
        boolean interrupted = Thread.interrupted();

        // Cancel all unfinished tasks
        for (Concur<?> task : tasksToCancel) {
            if (!task.isDone()) {
                task.cancel(true);
            }
        }

        // Ensure all child tasks are completed and their runners have terminated
        for (Concur<?> task : tasksToCancel) {
            // Prevent deadlocking if close is called from a child task within the scope
            if (task.executingThread() == Thread.currentThread()) {
                continue;
            }
            try {
                if (!observedTasks.contains(task)) {
                    task.awaitOutcome();
                }
            } catch (CancellationException ce) {
                if (!task.isCancelled()) {
                    if (primaryException == null) {
                        primaryException = ce;
                    } else if (primaryException != ce) {
                        primaryException.addSuppressed(ce);
                    }
                }
            } catch (Throwable t) {
                if (primaryException == null) {
                    primaryException = t;
                } else if (primaryException != t) {
                    primaryException.addSuppressed(t);
                }
            }
            // A cancelled FutureTask reports done immediately even while its
            // runner keeps executing; join the physical runner as well.
            boolean terminated = false;
            while (!terminated) {
                try {
                    task.awaitRunnerTermination();
                    terminated = true;
                } catch (ConcurInterruptedException e) {
                    interrupted = true;
                    Thread.interrupted();
                    if (primaryException == null) {
                        primaryException = e;
                    }
                }
            }
        }

        lock.lock();
        try {
            state = ScopeState.CLOSED;
            for (Concur<?> task : tasks) {
                task.ownerScope = null;
            }
            tasks.clear();
            observedTasks.clear();
        } finally {
            closeLatch.countDown();
            lock.unlock();
        }

        if (interrupted) {
            Thread.currentThread()
              .interrupt();
        }

        if (primaryException != null) {
            if (primaryException instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            if (primaryException instanceof Error error) {
                throw error;
            }
            throw new ConcurExecutionException(
              "Error closing task scope",
              primaryException);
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
     * @param inputTasks the tasks collection
     * @return the list of results in the same order as the inputs
     * @throws IllegalArgumentException if any task was not created by this scope
     */
    public <T> List<T> all(
      Collection<? extends Concur<? extends T>> inputTasks) {
        verifyScopeOwnership(inputTasks);
        try {
            return runtime.all(inputTasks);
        } finally {
            cleanSettledTasks(inputTasks);
        }
    }

    /**
     * Returns the result of the first task that succeeds and cancels the remaining tasks. If all tasks fail,
     * throws an {@link AggregateException} containing all failures.
     *
     * <p>This operation assumes ownership of its inputs. Cancellation affects every
     * consumer of a shared task. Interruption of the awaiting thread cancels all inputs.
     *
     * @param <T> the task result type
     * @param inputTasks the tasks collection
     * @return the first successful result
     * @throws IllegalArgumentException if any task was not created by this scope
     */
    public <T> T any(
      Collection<? extends Concur<? extends T>> inputTasks) {
        verifyScopeOwnership(inputTasks);
        try {
            return runtime.any(inputTasks);
        } finally {
            cleanSettledTasks(inputTasks);
        }
    }

    /**
     * Returns the result/exception of the first task that completes (succeeds,
     * fails, or cancels), and cancels all other tasks.
     *
     * <p>This operation assumes ownership of its inputs. Cancellation affects every
     * consumer of a shared task. Interruption of the awaiting thread cancels all inputs.
     *
     * @param <T> the task result type
     * @param inputTasks the tasks collection
     * @return the result of the first completed task
     * @throws IllegalArgumentException if any task was not created by this scope
     */
    public <T> T race(
      Collection<? extends Concur<? extends T>> inputTasks) {
        verifyScopeOwnership(inputTasks);
        try {
            return runtime.race(inputTasks);
        } finally {
            cleanSettledTasks(inputTasks);
        }
    }

    /**
     * Awaits all task outcomes without rethrowing task failures (wait interruption still throws),
     * returning an immutable snapshot of the task handles in input iteration order.
     *
     * @param <T> the task result type
     * @param inputTasks the tasks collection
     * @return an immutable snapshot of settled task handles
     * @throws IllegalArgumentException if any task was not created by this scope
     */
    public <T> Collection<Concur<? extends T>> allSettled(
      Collection<? extends Concur<? extends T>> inputTasks) {
        verifyScopeOwnership(inputTasks);
        try {
            return runtime.allSettled(inputTasks);
        } finally {
            cleanSettledTasks(inputTasks);
        }
    }

    /**
     * Awaits immutable outcome snapshots of this scope's children.
     * @param <T> result type
     * @param inputTasks tasks owned by this scope
     * @return outcomes in input iteration order
     */
    public <T> List<ConcurOutcome<T>> settledResults(
      Collection<? extends Concur<? extends T>> inputTasks) {
        verifyScopeOwnership(inputTasks);
        try {
            return runtime.settledResults(inputTasks);
        } finally {
            cleanSettledTasks(inputTasks);
        }
    }

    void verifyScopeOwnership(
      Collection<? extends Concur<?>> inputTasks) {
        if (inputTasks == null) {
            return;
        }
        for (Concur<?> task : inputTasks) {
            validateTaskOwner(task);
        }
    }

    void cleanSettledTasks(
      Collection<? extends Concur<?>> inputTasks) {
        if (inputTasks == null) {
            return;
        }
        for (Concur<?> task : inputTasks) {
            if (task.isDone()) {
                observedTasks.add(task);
                if (task.runnerTerminated.getCount() == 0) {
                    tasks.remove(task);
                    observedTasks.remove(task);
                    task.ownerScope = null;
                }
            }
        }
    }

    void validateTaskOwner(Concur<?> task) {
        Objects.requireNonNull(
          task,
          "task");
        if (task.ownerScopeId() != this.id) {
            throw new IllegalArgumentException(
              "Concur was not created by this scope: " + task.name());
        }
    }
}
