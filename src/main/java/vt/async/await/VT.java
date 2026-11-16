package vt.async.await;

import java.time.Duration;
import java.util.concurrent.Callable;

/**
 * Static facade providing a convenient async/await API backed by virtual threads.
 *
 * <p>Example usage:
 * <pre>{@code
 * Async<Customer> customerTask = VT.async(() -> customerService.findRequired(id));
 * Customer customer = VT.await(customerTask);
 * }</pre>
 *
 * <p>Static import usage:
 * <pre>{@code
 * import static vt.async.await.VT.async;
 * import static vt.async.await.VT.await;
 *
 * Async<Customer> customerTask = async(() -> customerService.findRequired(id));
 * Customer customer = await(customerTask);
 * }</pre>
 */
public final class VT {

    static final AsyncRuntime DEFAULT_RUNTIME = AsyncRuntime.builder().build();

    VT() {
    }

    /**
     * Submits a callable operation for immediate execution on a virtual thread.
     *
     * @param <T> the result type
     * @param operation the operation to execute
     * @return a Async representing the running operation
     */
    public static <T> Async<T> async(Callable<? extends T> operation) {
        return DEFAULT_RUNTIME.async(operation);
    }

    /**
     * Submits a named callable operation for immediate execution on a virtual thread.
     *
     * @param <T> the result type
     * @param taskName logical name for the task
     * @param operation the operation to execute
     * @return a Async representing the running operation
     */
    public static <T> Async<T> async(String taskName, Callable<? extends T> operation) {
        return DEFAULT_RUNTIME.async(taskName, operation);
    }

    /**
     * Submits a runnable operation for immediate execution on a virtual thread.
     *
     * @param operation the operation to execute
     * @return a Async representing the running operation
     */
    public static Async<Void> async(Runnable operation) {
        return DEFAULT_RUNTIME.async(operation);
    }

    /**
     * Submits a named runnable operation for immediate execution on a virtual thread.
     *
     * @param taskName logical name for the task
     * @param operation the operation to execute
     * @return a Async representing the running operation
     */
    public static Async<Void> async(String taskName, Runnable operation) {
        return DEFAULT_RUNTIME.async(taskName, operation);
    }

    /**
     * Awaits completion of the given task.
     *
     * @param <T> the result type
     * @param task the task to await
     * @return the result of the task
     */
    public static <T> T await(Async<T> task) {
        return DEFAULT_RUNTIME.await(task);
    }

    /**
     * Awaits completion of the given task up to the specified timeout.
     *
     * @param <T> the result type
     * @param task the task to await
     * @param timeout maximum duration to wait
     * @return the result of the task
     */
    public static <T> T await(Async<T> task, Duration timeout) {
        return DEFAULT_RUNTIME.await(task, timeout);
    }

    /**
     * Awaits completion of the given task up to the specified timeout, and cancels the task if it times out.
     *
     * @param <T> the result type
     * @param task the task to await
     * @param timeout maximum duration to wait
     * @return the result of the task
     */
    public static <T> T awaitAndCancel(Async<T> task, Duration timeout) {
        return DEFAULT_RUNTIME.awaitAndCancel(task, timeout);
    }

    /**
     * Creates a new structured {@link AsyncScope} using the default runtime.
     *
     * @return a new AsyncScope
     */
    public static AsyncScope scope() {
        return DEFAULT_RUNTIME.scope();
    }

    /**
     * Executes a scoped operation within an auto-closing {@link AsyncScope}.
     *
     * @param <T> the result type
     * @param operation the operation to execute
     * @return the result of the operation
     */
    public static <T> T scoped(ScopedOperation<T> operation) {
        return DEFAULT_RUNTIME.scoped(operation);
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
    public static <T> java.util.List<T> all(java.util.Collection<? extends Async<? extends T>> tasks) {
        return DEFAULT_RUNTIME.all(tasks);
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
    public static <T> T any(java.util.Collection<? extends Async<? extends T>> tasks) {
        return DEFAULT_RUNTIME.any(tasks);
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
    public static <T> T race(java.util.Collection<? extends Async<? extends T>> tasks) {
        return DEFAULT_RUNTIME.race(tasks);
    }

    /**
     * Awaits all task outcomes without rethrowing task failures (wait interruption still throws),
     * returning an immutable snapshot of the task handles in input iteration order.
     *
     * @param <T> the task result type
     * @param tasks the tasks collection
     * @return an immutable snapshot of settled task handles
     */
    public static <T> java.util.Collection<Async<? extends T>> allSettled(java.util.Collection<? extends Async<? extends T>> tasks) {
        return DEFAULT_RUNTIME.allSettled(tasks);
    }
    /**
     * Awaits immutable outcome snapshots, cancelling inputs on wait interruption.
     * @param <T> result type
     * @param tasks tasks owned by this operation
     * @return outcomes in input iteration order
     */
    public static <T> java.util.List<AsyncOutcome<T>> settledResults(
            java.util.Collection<? extends Async<? extends T>> tasks) {
        return DEFAULT_RUNTIME.settledResults(tasks);
    }

}
