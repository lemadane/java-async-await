package com.lemadane.concur;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import com.lemadane.concur.AggregateException;
import com.lemadane.concur.Concur;
import com.lemadane.concur.ConcurExecutionException;
import com.lemadane.concur.ConcurScope;

class CombinatorTest {

    @Test
    void testAllSuccess() {
        Concur<String> t1 = Concur.start(() -> "one");
        Concur<String> t2 = Concur.start(() -> "two");
        Concur<String> t3 = Concur.start(() -> "three");

        List<String> results = Concur.all(
          Arrays.asList(
            t1,
            t2,
            t3));
        assertEquals(
          Arrays.asList(
            "one",
            "two",
            "three"),
          results);
    }

    @Test
    void testOrFailFastAndCancelOthers()
      throws Exception {
        CountDownLatch runLatch = new CountDownLatch(1);
        CountDownLatch cancelLatch = new CountDownLatch(1);

        Concur<String> t1 = Concur.start(
          () -> {
              runLatch.countDown();
              try {
                  Thread.sleep(5000);
              } catch (InterruptedException e) {
                  cancelLatch.countDown();
              }
              return "slow";
          });

        Concur<String> t2 = Concur.start(
          () -> {
              runLatch.await();
              throw new IOException("immediate fail");
          });

        ConcurExecutionException ex = assertThrows(
          ConcurExecutionException.class,
          () -> {
              Concur.all(
                Arrays.asList(
                  t1,
                  t2));
          });

        assertInstanceOf(
          IOException.class,
          ex.getCause());
        assertEquals(
          "immediate fail",
          ex.getCause()
            .getMessage());

        assertTrue(
          cancelLatch.await(
            2,
            TimeUnit.SECONDS),
          "Other task should be cancelled and interrupted");
        assertTrue(
          t1.isCancelled());
    }

    @Test
    void testAnySuccess()
      throws Exception {
        CountDownLatch runLatch = new CountDownLatch(1);
        CountDownLatch cancelLatch = new CountDownLatch(1);

        Concur<String> t1 = Concur.start(
          () -> {
              runLatch.countDown();
              try {
                  Thread.sleep(5000);
              } catch (InterruptedException e) {
                  cancelLatch.countDown();
              }
              return "slow";
          });

        Concur<String> t2 = Concur.start(
          () -> {
              runLatch.await();
              return "fast success";
          });

        String result = Concur.any(
          Arrays.asList(
            t1,
            t2));
        assertEquals(
          "fast success",
          result);

        assertTrue(
          cancelLatch.await(
            2,
            TimeUnit.SECONDS),
          "Slow task should be cancelled");
        assertTrue(
          t1.isCancelled());
    }

    @Test
    void testAnyAllFail() {
        Concur<String> t1 = Concur.start(
          () -> {
              throw new IllegalArgumentException("fail 1");
          });
        Concur<String> t2 = Concur.start(
          () -> {
              throw new IOException("fail 2");
          });

        AggregateException ex = assertThrows(
          AggregateException.class,
          () -> {
              Concur.any(
                Arrays.asList(
                  t1,
                  t2));
          });

        assertEquals(
          "All tasks failed",
          ex.getMessage());
        assertEquals(
          2,
          ex.getCauses()
            .size());
    }

    @Test
    void testRaceSuccess()
      throws Exception {
        CountDownLatch runLatch = new CountDownLatch(1);
        CountDownLatch cancelLatch = new CountDownLatch(1);

        Concur<String> t1 = Concur.start(
          () -> {
              runLatch.countDown();
              try {
                  Thread.sleep(5000);
              } catch (InterruptedException e) {
                  cancelLatch.countDown();
              }
              return "slow";
          });

        Concur<String> t2 = Concur.start(
          () -> {
              runLatch.await();
              return "fast race win";
          });

        String result = Concur.race(
          Arrays.asList(
            t1,
            t2));
        assertEquals(
          "fast race win",
          result);

        assertTrue(
          cancelLatch.await(
            2,
            TimeUnit.SECONDS),
          "Slow task should be cancelled");
        assertTrue(
          t1.isCancelled());
    }

    @Test
    void testRaceFailure()
      throws Exception {
        CountDownLatch runLatch = new CountDownLatch(1);
        CountDownLatch cancelLatch = new CountDownLatch(1);

        Concur<String> t1 = Concur.start(
          () -> {
              runLatch.countDown();
              try {
                  Thread.sleep(5000);
              } catch (InterruptedException e) {
                  cancelLatch.countDown();
              }
              return "slow";
          });

        Concur<String> t2 = Concur.start(
          () -> {
              runLatch.await();
              throw new RuntimeException("fast fail");
          });

        RuntimeException ex = assertThrows(
          RuntimeException.class,
          () -> {
              Concur.race(
                Arrays.asList(
                  t1,
                  t2));
          });

        assertEquals(
          "fast fail",
          ex.getMessage());
        assertTrue(
          cancelLatch.await(
            2,
            TimeUnit.SECONDS),
          "Slow task should be cancelled");
        assertTrue(
          t1.isCancelled());
    }

    @Test
    void testAllSettled() {
        Concur<String> t1 = Concur.start(() -> "success");
        Concur<String> t2 = Concur.start(
          () -> {
              throw new RuntimeException("fail");
          });
        Concur<String> t3 = Concur.start(
          () -> {
              Thread.sleep(5000);
              return "never";
          });
        t3.cancel(true);

        Collection<Concur<? extends String>> settled
          = Concur.allSettled(
            Arrays.asList(
              t1,
              t2,
              t3));
        assertEquals(
          3,
          settled.size());
        assertTrue(
          t1.isDone() && !t1.isCancelled());
        assertTrue(
          t2.isDone() && t2.lifecycleState() == Concur.State.FAILED);
        assertTrue(
          t3.isDone() && t3.isCancelled());
    }

    @Test
    void testScopeOwnershipValidation() {
        try (ConcurScope scope1 = Concur.scope()) {
            Concur<String> task1 = scope1.start(() -> "scope 1");
            try (ConcurScope scope2 = Concur.scope()) {
                assertThrows(
                  IllegalArgumentException.class,
                  () -> {
                      scope2.all(
                        Arrays.asList(task1));
                  });
                assertThrows(
                  IllegalArgumentException.class,
                  () -> {
                      scope2.any(
                        Arrays.asList(task1));
                  });
                assertThrows(
                  IllegalArgumentException.class,
                  () -> {
                      scope2.race(
                        Arrays.asList(task1));
                  });
                assertThrows(
                  IllegalArgumentException.class,
                  () -> {
                      scope2.allSettled(
                        Arrays.asList(task1));
                  });
            }
        }
    }
}
