package com.lemadane.async.await;

import java.util.Objects;
import java.util.concurrent.Future;

/**
 * Immutable snapshot of a settled task's outcome. Values and causes are retained by
 * reference; their contents are not deep-copied.
 * @param <T> result type
 */
public sealed interface AsyncOutcome<T> {
    /** @return the terminal state represented by this outcome */
    Future.State state();

    /**
     * Successful outcome, including a null result.
     * @param <T> result type
     * @param value task result
     */
    record Success<T>(T value) implements AsyncOutcome<T> {
        @Override public Future.State state() { return Future.State.SUCCESS; }
    }

    /**
     * Failed outcome retaining the original exception or error.
     * @param <T> result type
     * @param cause original failure
     */
    record Failure<T>(Throwable cause) implements AsyncOutcome<T> {
        /** @param cause original failure */
        public Failure { Objects.requireNonNull(cause, "cause"); }
        @Override public Future.State state() { return Future.State.FAILED; }
    }

    /** @param <T> result type */
    record Cancelled<T>() implements AsyncOutcome<T> {
        @Override public Future.State state() { return Future.State.CANCELLED; }
    }
}
