package com.lemadane.async.await;

/**
 * Exception thrown when the thread awaiting a task is interrupted.
 */
public final class AsyncInterruptedException extends RuntimeException {
    static final long serialVersionUID = 1L;

    /**
     * Constructs a new exception with the specified message and cause.
     *
     * @param message the detail message
     * @param cause the underlying InterruptedException
     */
    public AsyncInterruptedException(String message, InterruptedException cause) {
        super(message, cause);
    }
}
