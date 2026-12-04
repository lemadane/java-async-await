package example;

import org.junit.jupiter.api.Test;

import com.lemadane.concur.Concur;
import com.lemadane.concur.ConcurTimeoutException;

import java.time.Duration;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JavaConcurExampleTest {

    @Test
    void verifiesBasicJavaConcurExample() {
        assertEquals("Profile(C123) + Orders(C123)", JavaConcurExample.loadCustomerData("C123"));
        assertEquals("Customer(C123) + Points(100)", JavaConcurExample.loadWithCustomRuntime("C123"));
    }

    @Test
    void verifiesScopedLambda() {
        assertEquals("Profile(C123)", JavaConcurExample.loadScopedLambda("C123"));
    }

    @Test
    void verifiesOnCompleteCallback() {
        AtomicBoolean called = new AtomicBoolean(false);
        String result = JavaConcurExample.loadWithOnCompleteCallback("C123", () -> called.set(true));
        assertEquals("Profile(C123)", result);
        assertTrue(called.get());
    }

    @Test
    void verifiesUnstartedTask() {
        String result = JavaConcurExample.loadUnstartedTask("C123");
        assertEquals("LazyProfile(C123)", result);
    }

    @Test
    void verifiesAllCombinator() {
        List<String> results = JavaConcurExample.loadAllServices("C123");
        assertEquals(Arrays.asList("Profile(C123)", "Orders(C123)", "Preferences(C123)"), results);
    }

    @Test
    void verifiesRaceCombinator() {
        String fastest = JavaConcurExample.loadFastestProvider();
        assertEquals("Fast Provider", fastest);
    }

    @Test
    void verifiesAnyCombinator() {
        String anyAvailable = JavaConcurExample.loadAnyAvailableProvider();
        assertEquals("Backup Provider", anyAvailable);
    }

    @Test
    void verifiesAllSettledCombinator() {
        Collection<Concur<? extends String>> settled = JavaConcurExample.loadSettledSummary();
        assertEquals(3, settled.size());
    }

    @Test
    void verifiesAwaitAndCancel() {
        String result = JavaConcurExample.loadWithStrictTimeout("C123", Duration.ofSeconds(2));
        assertEquals("Profile(C123)", result);
    }

    @Test
    void verifiesAwaitAndCancelTimeout() {
        Concur<String> slowTask = com.lemadane.concur.Concur.start(() -> {
            Thread.sleep(5000);
            return "too slow";
        });
        assertThrows(ConcurTimeoutException.class, () ->
                slowTask.awaitAndCancel(Duration.ofMillis(50))
        );
        assertTrue(slowTask.isCancelled());
    }
}
