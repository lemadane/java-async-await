package com.lemadane.async.await;

import org.junit.jupiter.api.Test;

import com.lemadane.async.await.AggregateException;
import com.lemadane.async.await.Async;
import com.lemadane.async.await.AsyncExecutionException;
import com.lemadane.async.await.AsyncScope;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;

class CombinatorTest {

    @Test
    void testAllSuccess() {
        Async<String> t1 = Async.start(() -> "one");
        Async<String> t2 = Async.start(() -> "two");
        Async<String> t3 = Async.start(() -> "three");

        List<String> results = Async.all(Arrays.asList(t1, t2, t3));
        assertEquals(Arrays.asList("one", "two", "three"), results);
    }

    @Test
    void testOrFailFastAndCancelOthers() throws Exception {
        CountDownLatch runLatch = new CountDownLatch(1);
        CountDownLatch cancelLatch = new CountDownLatch(1);

        Async<String> t1 = Async.start(() -> {
            runLatch.countDown();
            try {
                Thread.sleep(5000);
            } catch (InterruptedException e) {
                cancelLatch.countDown();
            }
            return "slow";
        });

        Async<String> t2 = Async.start(() -> {
            runLatch.await();
            throw new IOException("immediate fail");
        });

        AsyncExecutionException ex = assertThrows(AsyncExecutionException.class, () -> {
            Async.all(Arrays.asList(t1, t2));
        });

        assertInstanceOf(IOException.class, ex.getCause());
        assertEquals("immediate fail", ex.getCause().getMessage());

        assertTrue(cancelLatch.await(2, TimeUnit.SECONDS), "Other task should be cancelled and interrupted");
        assertTrue(t1.isCancelled());
    }

    @Test
    void testAnySuccess() throws Exception {
        CountDownLatch runLatch = new CountDownLatch(1);
        CountDownLatch cancelLatch = new CountDownLatch(1);

        Async<String> t1 = Async.start(() -> {
            runLatch.countDown();
            try {
                Thread.sleep(5000);
            } catch (InterruptedException e) {
                cancelLatch.countDown();
            }
            return "slow";
        });

        Async<String> t2 = Async.start(() -> {
            runLatch.await();
            return "fast success";
        });

        String result = Async.any(Arrays.asList(t1, t2));
        assertEquals("fast success", result);

        assertTrue(cancelLatch.await(2, TimeUnit.SECONDS), "Slow task should be cancelled");
        assertTrue(t1.isCancelled());
    }

    @Test
    void testAnyAllFail() {
        Async<String> t1 = Async.start(() -> {
            throw new IllegalArgumentException("fail 1");
        });
        Async<String> t2 = Async.start(() -> {
            throw new IOException("fail 2");
        });

        AggregateException ex = assertThrows(AggregateException.class, () -> {
            Async.any(Arrays.asList(t1, t2));
        });

        assertEquals("All tasks failed", ex.getMessage());
        assertEquals(2, ex.getCauses().size());
    }

    @Test
    void testRaceSuccess() throws Exception {
        CountDownLatch runLatch = new CountDownLatch(1);
        CountDownLatch cancelLatch = new CountDownLatch(1);

        Async<String> t1 = Async.start(() -> {
            runLatch.countDown();
            try {
                Thread.sleep(5000);
            } catch (InterruptedException e) {
                cancelLatch.countDown();
            }
            return "slow";
        });

        Async<String> t2 = Async.start(() -> {
            runLatch.await();
            return "fast race win";
        });

        String result = Async.race(Arrays.asList(t1, t2));
        assertEquals("fast race win", result);

        assertTrue(cancelLatch.await(2, TimeUnit.SECONDS), "Slow task should be cancelled");
        assertTrue(t1.isCancelled());
    }

    @Test
    void testRaceFailure() throws Exception {
        CountDownLatch runLatch = new CountDownLatch(1);
        CountDownLatch cancelLatch = new CountDownLatch(1);

        Async<String> t1 = Async.start(() -> {
            runLatch.countDown();
            try {
                Thread.sleep(5000);
            } catch (InterruptedException e) {
                cancelLatch.countDown();
            }
            return "slow";
        });

        Async<String> t2 = Async.start(() -> {
            runLatch.await();
            throw new RuntimeException("fast fail");
        });

        RuntimeException ex = assertThrows(RuntimeException.class, () -> {
            Async.race(Arrays.asList(t1, t2));
        });

        assertEquals("fast fail", ex.getMessage());
        assertTrue(cancelLatch.await(2, TimeUnit.SECONDS), "Slow task should be cancelled");
        assertTrue(t1.isCancelled());
    }

    @Test
    void testAllSettled() {
        Async<String> t1 = Async.start(() -> "success");
        Async<String> t2 = Async.start(() -> {
            throw new RuntimeException("fail");
        });
        Async<String> t3 = Async.start(() -> {
            Thread.sleep(5000);
            return "never";
        });
        t3.cancel(true);

        Collection<Async<? extends String>> settled = Async.allSettled(Arrays.asList(t1, t2, t3));
        assertEquals(3, settled.size());
        assertTrue(t1.isDone() && !t1.isCancelled());
        assertTrue(t2.isDone() && t2.lifecycleState() == Async.State.FAILED);
        assertTrue(t3.isDone() && t3.isCancelled());
    }

    @Test
    void testScopeOwnershipValidation() {
        try (AsyncScope scope1 = Async.scope()) {
            Async<String> task1 = scope1.start(() -> "scope 1");
            try (AsyncScope scope2 = Async.scope()) {
                assertThrows(IllegalArgumentException.class, () -> {
                    scope2.all(Arrays.asList(task1));
                });
                assertThrows(IllegalArgumentException.class, () -> {
                    scope2.any(Arrays.asList(task1));
                });
                assertThrows(IllegalArgumentException.class, () -> {
                    scope2.race(Arrays.asList(task1));
                });
                assertThrows(IllegalArgumentException.class, () -> {
                    scope2.allSettled(Arrays.asList(task1));
                });
            }
        }
    }
}
