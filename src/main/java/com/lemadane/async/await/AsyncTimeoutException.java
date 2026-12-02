package com.lemadane.async.await;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.TimeoutException;

/**
 * Exception thrown when an await operation times out before task completion.
 */
public final class AsyncTimeoutException extends RuntimeException {
    static final long serialVersionUID = 1L;

    final String taskName;
    final Duration timeout;

    /**
     * Constructs a AsyncTimeoutException.
     *
     * @param taskName the name of the task that timed out
     * @param timeout the requested timeout duration
     * @param cause the underlying TimeoutException
     */
    public AsyncTimeoutException(String taskName, Duration timeout, TimeoutException cause) {
        super("Async '" + (taskName != null ? taskName : "anonymous") + "' timed out after " + timeout, cause);
        this.taskName = taskName != null ? taskName : "anonymous";
        this.timeout = Objects.requireNonNull(timeout, "timeout");
    }

    /**
     * Returns the task name.
     *
     * @return the task name
     */
    public String taskName() {
        return taskName;
    }

    /**
     * Returns the requested timeout duration.
     *
     * @return the timeout duration
     */
    public Duration timeout() {
        return timeout;
    }
}
