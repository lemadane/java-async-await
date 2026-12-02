package com.lemadane.async.await.internal;

import org.junit.jupiter.api.Test;

import com.lemadane.async.await.internal.VirtualThreadLauncher;

import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

class VirtualThreadLauncherTest {
    @Test
    void launcherUsesConfiguredNamesSequenceAndExceptionHandler() throws Exception {
        AtomicReference<Throwable> caught = new AtomicReference<>();
        Thread.UncaughtExceptionHandler handler = (thread, failure) -> caught.set(failure);
        VirtualThreadLauncher launcher = new VirtualThreadLauncher("test-", handler);
        Error failure = new AssertionError("task failure");
        Thread named = launcher.createUnstarted("named", () -> { throw failure; });
        Thread anonymous = launcher.createUnstarted(" ", () -> {});
        assertEquals("test-", launcher.threadNamePrefix);
        assertSame(handler, launcher.uncaughtExceptionHandler);
        assertEquals(2, launcher.sequence.get());
        assertEquals("test-named-1", named.getName());
        assertEquals("test-2", anonymous.getName());
        assertEquals(Thread.State.NEW, named.getState());
        assertTrue(named.isVirtual());
        named.start();
        named.join(2000);
        assertFalse(named.isAlive());
        assertSame(failure, caught.get());
        assertThrows(NullPointerException.class, () -> launcher.createUnstarted(null, null));
        assertEquals(2, launcher.sequence.get());
    }
}
