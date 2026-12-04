package com.lemadane.concur;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.lemadane.concur.internal.ExceptionSupport;

/**
 * Represents an asynchronous operation running on a virtual thread.
 *
 * @param <T> the result type
 */
public final class Concur<T>
  implements Future<T> {

    private static final class DefaultRuntime {
        private static final ConcurRuntime INSTANCE =
          ConcurRuntime.builder()
          .build();
    }

    /**
     * Submits a callable operation for immediate execution on a virtual thread.
     *
     * @param <T> the result type
     * @param operation the operation to execute
     * @return a Concur representing the running operation
     */
    public static <T> Concur<T> start(
      Callable<? extends T> operation) {
        return DefaultRuntime.INSTANCE.start(operation);
    }

    /**
     * Submits a named callable operation for immediate execution on a virtual thread.
     *
     * @param <T> the result type
     * @param taskName logical name for the task
     * @param operation the operation to execute
     * @return a Concur representing the running operation
     */
    public static <T> Concur<T> start(
      String taskName,
      Callable<? extends T> operation) {
        return DefaultRuntime.INSTANCE.start(
          taskName,
          operation);
    }

    /**
     * Submits a runnable operation for immediate execution on a virtual thread.
     *
     * @param operation the operation to execute
     * @return a Concur representing the running operation
     */
    public static Concur<Void> start(Runnable operation) {
        return DefaultRuntime.INSTANCE.start(operation);
    }

    /**
     * Submits a named runnable operation for immediate execution on a virtual thread.
     *
     * @param taskName logical name for the task
     * @param operation the operation to execute
     * @return a Concur representing the running operation
     */
    public static Concur<Void> start(
      String taskName,
      Runnable operation) {
        return DefaultRuntime.INSTANCE.start(
          taskName,
          operation);
    }

    /**
     * Creates a new structured {@link ConcurScope} using the default runtime.
     *
     * @return a new ConcurScope
     */
    public static ConcurScope scope() {
        return DefaultRuntime.INSTANCE.scope();
    }

    /**
     * Executes a scoped operation within an auto-closing {@link ConcurScope}.
     *
     * @param <T> the result type
     * @param operation the operation to execute
     * @return the result of the operation
     */
    public static <T> T scoped(ScopedOperation<T> operation) {
        return DefaultRuntime.INSTANCE.scoped(operation);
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
    public static <T> java.util.List<T> all(
      java.util.Collection<? extends Concur<? extends T>> tasks) {
        return DefaultRuntime.INSTANCE.all(tasks);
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
    public static <T> T any(
      java.util.Collection<? extends Concur<? extends T>> tasks) {
        return DefaultRuntime.INSTANCE.any(tasks);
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
    public static <T> T race(
      java.util.Collection<? extends Concur<? extends T>> tasks) {
        return DefaultRuntime.INSTANCE.race(tasks);
    }

    /**
     * Awaits all task outcomes without rethrowing task failures (wait interruption still throws),
     * returning an immutable snapshot of the task handles in input iteration order.
     *
     * @param <T> the task result type
     * @param tasks the tasks collection
     * @return an immutable snapshot of settled task handles
     */
    public static <T> java.util.Collection<Concur<? extends T>> allSettled(
      java.util.Collection<? extends Concur<? extends T>> tasks) {
        return DefaultRuntime.INSTANCE.allSettled(tasks);
    }
    /**
     * Awaits immutable outcome snapshots, cancelling inputs on wait interruption.
     * @param <T> result type
     * @param tasks tasks owned by this operation
     * @return outcomes in input iteration order
     */
    public static <T> java.util.List<ConcurOutcome<T>> settledResults(
      java.util.Collection<? extends Concur<? extends T>> tasks) {
        return DefaultRuntime.INSTANCE.settledResults(tasks);
    }

    static final System.Logger LOGGER = System.getLogger(
      Concur.class.getName());

    /**
     * Internal lifecycle states of a task.
     */
    public enum State {
        /** The task has been created but not yet started. */
        CREATED,
        /** The task is currently running. */
        RUNNING,
        /** The task finished successfully. */
        SUCCESS,
        /** The task finished with an error. */
        FAILED,
        /** The task was cancelled before or during execution. */
        CANCELLED
    }

    final String name;
    final ManagedFutureTask<T> futureTask;
    volatile Thread executingThread;
    final Runnable startAction;

    final java.util.concurrent.CopyOnWriteArrayList<Runnable> completionListeners =
      new java.util.concurrent.CopyOnWriteArrayList<>();
    final java.util.concurrent.locks.ReentrantLock stateLock =
      new java.util.concurrent.locks.ReentrantLock();
    final java.util.concurrent.atomic.AtomicBoolean completionPublished =
      new java.util.concurrent.atomic.AtomicBoolean(false);
    final java.util.concurrent.CountDownLatch listenerDispatchDone =
      new java.util.concurrent.CountDownLatch(1);
    final java.util.concurrent.CountDownLatch runnerTerminated =
      new java.util.concurrent.CountDownLatch(1);
    volatile boolean runnerStarted = false;
    volatile Thread listenerDispatchThread;
    volatile State state = State.CREATED;
    volatile ConcurScope ownerScope;
    volatile long ownerScopeId = -1L;

    void setOwnerScopeId(long ownerScopeId) {
        this.ownerScopeId = ownerScopeId;
    }

    long ownerScopeId() {
        return ownerScopeId;
    }

    Concur(
      String name,
      Callable<T> callable,
      java.util.function.Function<Concur<T>, Runnable> startActionFactory) {
        this.name = name != null && !name.isBlank()
          ? name
          : "anonymous";
        this.futureTask = new ManagedFutureTask<>(
          callable,
          this);
        this.startAction = Objects.requireNonNull(
          startActionFactory.apply(this),
          "startAction");
    }

    void setExecutingThread(Thread thread) {
        this.executingThread = thread;
    }

    ManagedFutureTask<T> futureTask() {
        return futureTask;
    }

    void notifyListeners() {
        java.util.List<Runnable> copy;
        stateLock.lock();
        try {
            copy = new java.util.ArrayList<>(completionListeners);
            completionListeners.clear();
        } finally {
            stateLock.unlock();
        }

        for (Runnable listener : copy) {
            try {
                listener.run();
            } catch (Throwable t) {
                LOGGER.log(
                  System.Logger.Level.WARNING,
                  "Exception thrown by completion listener of task '" + name + "'",
                  t);
            }
        }
    }

    /**
     * Registers a callback listener to be executed when the task completes.
     * Listeners registered before completion publication run on the publishing thread
     * (normally the worker, or the caller cancelling/rejecting the task). Listeners
     * registered after publication run immediately on the registering thread and may
     * overlap earlier listeners. Listener failures are logged and do not alter the result.
     * Keep listeners short; do not wait for work that itself depends on these listeners.
     *
     * @param listener the listener callback
     */
    public void onComplete(Runnable listener) {
        Objects.requireNonNull(
          listener,
          "listener");
        if (futureTask.isDone() && !completionPublished.get()) {
            completeFromFuture(futureTask);
        }

        boolean runImmediately = false;
        stateLock.lock();
        try {
            if (completionPublished.get()) {
                runImmediately = true;
            } else {
                completionListeners.add(listener);
            }
        } finally {
            stateLock.unlock();
        }
        if (runImmediately) {
            try {
                listener.run();
            } catch (Throwable t) {
                LOGGER.log(
                  System.Logger.Level.WARNING,
                  "Exception thrown by completion listener of task '" + name + "'",
                  t);
            }
        }
    }

    /**
     * Returns the current lifecycle state of this task.
     *
     * @return the task state
     */
    public State lifecycleState() {
        stateLock.lock();
        try {
            // Consult the authoritative future state first so queries never
            // contradict isDone() during the completion-publication window.
            if (futureTask.isCancelled()) {
                return State.CANCELLED;
            }
            if (futureTask.isDone()) {
                try {
                    Future.State fState = futureTask.state();
                    if (fState == Future.State.SUCCESS) {
                        return State.SUCCESS;
                    } else if (fState == Future.State.FAILED) {
                        return State.FAILED;
                    } else if (fState == Future.State.CANCELLED) {
                        return State.CANCELLED;
                    }
                } catch (Exception e) {
                    return State.FAILED;
                }
            }
            return state;
        } finally {
            stateLock.unlock();
        }
    }

    @Override
    public java.util.concurrent.Future.State state() {
        stateLock.lock();
        try {
            if (futureTask.isCancelled()) {
                return java.util.concurrent.Future.State.CANCELLED;
            }
            if (futureTask.isDone()) {
                return futureTask.state();
            }
            return java.util.concurrent.Future.State.RUNNING;
        } finally {
            stateLock.unlock();
        }
    }

    /**
     * Starts execution of the task's thread if it is in the CREATED state.
     *
     * <p>If submission fails (e.g. the executor rejects the task), the task
     * transitions to FAILED and the exception is rethrown to the caller.
     */
    public void start() {
        boolean shouldStart = false;
        stateLock.lock();
        try {
            if (state == State.CREATED) {
                state = State.RUNNING;
                shouldStart = true;
            }
        } finally {
            stateLock.unlock();
        }
        if (!shouldStart) {
            return;
        }
        try {
            startAction.run();
        } catch (RuntimeException | Error e) {
            // Ensure awaiters unblock instead of hanging on a task that never ran.
            futureTask.fail(e);
            runnerTerminated.countDown();
            throw e;
        }
    }

    void completeFromFuture(ManagedFutureTask<T> future) {
        State terminalState = determineTerminalState(future);

        boolean transitioned = false;
        stateLock.lock();
        try {
            if (state == State.CREATED || state == State.RUNNING) {
                state = terminalState;
                transitioned = true;
                listenerDispatchThread = Thread.currentThread();
                completionPublished.set(true);
            }
        } finally {
            stateLock.unlock();
        }

        if (transitioned) {
            try {
                notifyListeners();
            } finally {
                listenerDispatchThread = null;
                listenerDispatchDone.countDown();
            }
        }
    }

    /**
     * Waits until listener dispatch for this task has finished, unless called
     * from the thread currently performing the dispatch (e.g. a listener that
     * awaits its own task).
     */
    void awaitListenerDispatch() {
        if (listenerDispatchDone.getCount() == 0 || listenerDispatchThread == Thread.currentThread()) {
            return;
        }
        try {
            listenerDispatchDone.await();
        } catch (InterruptedException e) {
            throw ExceptionSupport.handleInterrupted(e);
        }
    }

    void awaitListenerDispatch(long nanos)
      throws InterruptedException, TimeoutException {
        if (listenerDispatchThread == Thread.currentThread()) {
            return;
        }
        if (!listenerDispatchDone.await(
          Math.max(
            0L,
            nanos),
          TimeUnit.NANOSECONDS)) {
            throw new TimeoutException(
              "Completion listeners did not finish");
        }
    }

    /**
     * Waits until the physical runner of this task has terminated (its thread
     * has exited the FutureTask run), not merely until the task is marked done.
     * Returns immediately for tasks that were never started.
     */
    void awaitRunnerTermination() {
        stateLock.lock();
        try {
            if (state == State.CREATED) {
                return;
            }
        } finally {
            stateLock.unlock();
        }
        // If the future is already done but the runner never started, the
        // runner body can never execute (e.g. cancelled before start) — there
        // is nothing physical to join.
        if (!runnerStarted && futureTask.isDone()) {
            return;
        }
        try {
            runnerTerminated.await();
        } catch (InterruptedException e) {
            throw ExceptionSupport.handleInterrupted(e);
        }
    }

    /**
     * Marks the runner as terminated without it ever having run, e.g. when
     * submission failed or an executor discarded the runner.
     */
    void abandonRunner() {
        runnerTerminated.countDown();
    }

    boolean isRunnerStarted() {
        return runnerStarted;
    }

    State determineTerminalState(ManagedFutureTask<T> future) {
        if (future.isCancelled()) {
            return State.CANCELLED;
        }
        try {
            Future.State fState = future.state();
            if (fState == Future.State.SUCCESS) {
                return State.SUCCESS;
            } else if (fState == Future.State.FAILED) {
                return State.FAILED;
            } else if (fState == Future.State.CANCELLED) {
                return State.CANCELLED;
            }
        } catch (Exception e) {
            return State.FAILED;
        }
        return State.FAILED;
    }

    /**
     * Returns the underlying thread executing this task.
     *
     * @return the executing thread
     */
    Thread executingThread() {
        return executingThread;
    }

    /**
     * Awaits the task outcome and all listeners registered before completion publication.
     * This applies equally to success, failure, and cancellation. Unlike {@link #get()},
     * this waits for listener dispatch. A listener awaiting its own task skips that wait.
     *
     * @return the result of the task
     * @throws RuntimeException if the task threw an unchecked exception or was cancelled
     * @throws ConcurExecutionException if the task threw a checked exception
     * @throws ConcurInterruptedException if the awaiting thread was interrupted
     */
    public T await() {
        ConcurScope owner = ownerScope;
        return owner == null
          ? awaitOutcome()
          : owner.observeAwait(
            this,
            this::awaitOutcome);
    }

    T awaitOutcome() {
        T result = null;
        ExecutionException failure = null;
        CancellationException cancellation = null;
        try {
            result = futureTask.get();
        } catch (InterruptedException e) {
            throw ExceptionSupport.handleInterrupted(e);
        } catch (ExecutionException e) {
            failure = e;
        } catch (CancellationException e) {
            cancellation = e;
        }
        // Only the completion publisher dispatches listeners; awaiters never run them.
        awaitListenerDispatch();
        if (failure != null) {
            throw ExceptionSupport.unwrapAndRethrow(failure);
        }
        if (cancellation != null) {
            throw cancellation;
        }
        return result;
    }

    /**
     * Awaits the task outcome and pre-publication listeners within one timeout budget.
     * A listener timeout can occur even if {@link #isDone()} is true. It does not alter
     * the outcome; {@link #get()} remains available to retrieve the result alone.
     *
     * @param timeout the maximum duration to wait
     * @return the result of the task
     * @throws ConcurTimeoutException if the task did not complete within the timeout
     * @throws RuntimeException if the task threw an unchecked exception or was cancelled
     * @throws ConcurExecutionException if the task threw a checked exception
     * @throws ConcurInterruptedException if the awaiting thread was interrupted
     */
    public T await(Duration timeout) {
        ConcurScope owner = ownerScope;
        return owner == null
          ? awaitOutcome(timeout)
          : owner.observeAwait(
            this,
            () -> awaitOutcome(timeout));
    }

    T awaitOutcome(Duration timeout) {
        long nanos = toNanosSafe(timeout);
        long started = System.nanoTime();
        T result = null;
        ExecutionException failure = null;
        CancellationException cancellation = null;
        try {
            try {
                result = futureTask.get(
                  nanos,
                  TimeUnit.NANOSECONDS);
            } catch (ExecutionException e) {
                failure = e;
            } catch (CancellationException e) {
                cancellation = e;
            }
            long elapsed = System.nanoTime() - started;
            awaitListenerDispatch(
              nanos - Math.max(
                0L,
                elapsed));
        } catch (InterruptedException e) {
            throw ExceptionSupport.handleInterrupted(e);
        } catch (TimeoutException e) {
            throw new ConcurTimeoutException(
              name,
              timeout,
              e);
        }
        if (failure != null) {
            throw ExceptionSupport.unwrapAndRethrow(failure);
        }
        if (cancellation != null) {
            throw cancellation;
        }
        return result;
    }

    /**
     * Awaits this task within the timeout, requesting cancellation on expiration.
     * Cancellation is cooperative; cleanup can outlast the wait timeout.
     *
     * @param timeout maximum duration to wait
     * @return the operation result
     * @throws ConcurTimeoutException if the wait times out
     */
    public T awaitAndCancel(Duration timeout) {
        try {
            return await(timeout);
        } catch (ConcurTimeoutException e) {
            cancel(true);
            throw e;
        }
    }

    static long toNanosSafe(Duration duration) {
        Objects.requireNonNull(
          duration,
          "timeout duration");
        if (duration.isNegative()) {
            throw new IllegalArgumentException(
              "Timeout duration must not be negative: " + duration);
        }
        if (duration.isZero()) {
            return 0L;
        }
        try {
            return duration.toNanos();
        } catch (ArithmeticException e) {
            return Long.MAX_VALUE;
        }
    }

    /**
     * Cancels execution of this task, interrupting its virtual thread if running.
     *
     * @return {@code true} if the task transitioned to CANCELLED state successfully
     */
    public boolean cancel() {
        return cancel(true);
    }

    @Override
    public boolean cancel(boolean mayInterruptIfRunning) {
        stateLock.lock();
        try {
            if (state == State.SUCCESS || state == State.FAILED || state == State.CANCELLED) {
                return false;
            }
        } finally {
            stateLock.unlock();
        }
        return futureTask.cancel(mayInterruptIfRunning);
    }

    @Override
    public boolean isCancelled() {
        return futureTask.isCancelled();
    }

    @Override
    public boolean isDone() {
        return futureTask.isDone();
    }

    @Override
    public T get()
      throws InterruptedException, ExecutionException {
        return futureTask.get();
    }

    @Override
    public T get(
      long timeout,
      TimeUnit unit)
      throws InterruptedException, ExecutionException, TimeoutException {
        return futureTask.get(
          timeout,
          unit);
    }

    /**
     * Returns the name of this task.
     *
     * @return the task name
     */
    public String name() {
        return name;
    }

    /**
     * Returns whether the task is logically running on a live worker. Cancellation
     * makes this false even if the operation has not stopped. Use {@link #isExecuting()}
     * to inspect physical execution, including completion-listener dispatch.
     *
     * @return {@code true} if running
     */
    public boolean isRunning() {
        stateLock.lock();
        try {
            if (state != State.RUNNING) {
                return false;
            }
            Thread thread = executingThread;
            return thread != null && thread.isAlive();
        } finally {
            stateLock.unlock();
        }
    }

    /**
     * Returns whether the runner has started and has not yet exited, even after cancellation.
     * @return whether physical execution is still in progress
     */
    public boolean isExecuting() {
        return runnerStarted && runnerTerminated.getCount() != 0;
    }

    /**
     * Returns whether the underlying executing thread is a virtual thread.
     *
     * @return {@code true} if virtual thread
     */
    public boolean isVirtualThread() {
        Thread thread = executingThread;
        return thread != null && thread.isVirtual();
    }

    static final class ManagedFutureTask<T>
      extends FutureTask<T> {
        final Concur<T> owner;

        ManagedFutureTask(
          Callable<T> callable,
          Concur<T> owner) {
            super(callable);
            this.owner = owner;
        }

        @Override
        public void run() {
            owner.runnerStarted = true;
            try {
                super.run();
            } finally {
                owner.runnerTerminated.countDown();
            }
        }

        /** Completes this task exceptionally, e.g. when submission failed. */
        void fail(Throwable t) {
            setException(t);
        }

        @Override
        protected void done() {
            owner.completeFromFuture(this);
        }
    }
}
