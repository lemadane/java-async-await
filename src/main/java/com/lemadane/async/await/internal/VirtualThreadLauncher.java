package com.lemadane.async.await.internal;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Internal launcher helper for starting virtual threads.
 */
public final class VirtualThreadLauncher {

    final String threadNamePrefix;
    final Thread.UncaughtExceptionHandler uncaughtExceptionHandler;
    final AtomicLong sequence = new AtomicLong();

    public VirtualThreadLauncher(String threadNamePrefix, Thread.UncaughtExceptionHandler uncaughtExceptionHandler) {
        this.threadNamePrefix = Objects.requireNonNull(threadNamePrefix, "threadNamePrefix");
        this.uncaughtExceptionHandler = uncaughtExceptionHandler != null ? uncaughtExceptionHandler
                : (t, e) -> System.getLogger(VirtualThreadLauncher.class.getName()).log(
                        System.Logger.Level.ERROR,
                        "Uncaught exception in async task thread '" + t.getName() + "'", e);
    }

    public Thread createUnstarted(String logicalName, Runnable task) {
        Objects.requireNonNull(task, "task");
        long index = sequence.incrementAndGet();
        String threadName;
        if (logicalName != null && !logicalName.isBlank()) {
            threadName = threadNamePrefix + logicalName + "-" + index;
        } else {
            threadName = threadNamePrefix + index;
        }

        return Thread.ofVirtual()
                .name(threadName)
                .uncaughtExceptionHandler(uncaughtExceptionHandler)
                .unstarted(task);
    }
}
