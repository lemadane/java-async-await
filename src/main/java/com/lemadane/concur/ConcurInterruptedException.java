package com.lemadane.concur;

/**
 * Exception thrown when the thread awaiting a task is interrupted.
 */
public final class ConcurInterruptedException
  extends RuntimeException {
    static final long serialVersionUID = 1L;

    /**
     * Constructs a new exception with the specified message and cause.
     *
     * @param message the detail message
     * @param cause the underlying InterruptedException
     */
    public ConcurInterruptedException(
      String message,
      InterruptedException cause) {
        super(
          message,
          cause);
    }
}
