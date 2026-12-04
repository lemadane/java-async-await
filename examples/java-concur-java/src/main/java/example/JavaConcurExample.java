package example;

import static com.lemadane.concur.Concur.start;

import java.time.Duration;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

import com.lemadane.concur.Concur;
import com.lemadane.concur.ConcurRuntime;
import com.lemadane.concur.ConcurScope;

/**
 * Example demonstrating usages of Java Concur combinator APIs and helper utilities.
 */
public class JavaConcurExample {

    /**
     * Loads customer data sequentially using Concur.start and instance await.
     *
     * @param customerId the customer ID
     * @return combined customer data
     */
    public static String loadCustomerData(String customerId) {
        Concur<String> profileTask = start("profile-task", () -> "Profile(" + customerId + ")");
        Concur<String> ordersTask = start("orders-task", () -> "Orders(" + customerId + ")");

        return profileTask.await() + " + " + ordersTask.await();
    }

    /**
     * Loads customer data within a custom ConcurRuntime and ConcurScope.
     *
     * @param customerId the customer ID
     * @return combined customer data
     */
    public static String loadWithCustomRuntime(String customerId) {
        ConcurRuntime customRuntime = ConcurRuntime.builder()
                .threadNamePrefix("booking-task-")
                .build();

        try (ConcurScope scope = customRuntime.scope()) {
            Concur<String> customerTask = scope.start("load-customer", () -> "Customer(" + customerId + ")");
            Concur<String> pointsTask = scope.start("load-points", () -> "Points(100)");

            return customerTask.await() + " + " + pointsTask.await();
        }
    }

    /**
     * Demonstrates Concur.scoped functional lambda wrapper.
     *
     * @param customerId the customer ID
     * @return customer profile string
     */
    public static String loadScopedLambda(String customerId) {
        return Concur.scoped(scope -> {
            Concur<String> profileTask = scope.start("load-profile", () -> "Profile(" + customerId + ")");
            return profileTask.await();
        });
    }

    /**
     * Demonstrates task.onComplete callback registration.
     *
     * @param customerId customer ID
     * @param callback completion listener
     * @return profile string
     */
    public static String loadWithOnCompleteCallback(String customerId, Runnable callback) {
        Concur<String> task = start(() -> "Profile(" + customerId + ")");
        task.onComplete(callback);
        return task.await();
    }

    /**
     * Demonstrates creating an unstarted task and starting it explicitly.
     *
     * @param customerId customer ID
     * @return profile string
     */
    public static String loadUnstartedTask(String customerId) {
        ConcurRuntime runtime = ConcurRuntime.builder().build();
        Concur<String> unstarted = runtime.createUnstartedTask("lazy-task", () -> "LazyProfile(" + customerId + ")");
        unstarted.start();
        return unstarted.await();
    }

    /**
     * Demonstrates Concur.all combinator to await all tasks concurrently.
     *
     * @param customerId the customer ID
     * @return list of results from all tasks
     */
    public static List<String> loadAllServices(String customerId) {
        Concur<String> p1 = start(() -> "Profile(" + customerId + ")");
        Concur<String> p2 = start(() -> "Orders(" + customerId + ")");
        Concur<String> p3 = start(() -> "Preferences(" + customerId + ")");

        return Concur.all(Arrays.asList(p1, p2, p3));
    }

    /**
     * Demonstrates Concur.race combinator to return whichever task settles first.
     *
     * @return the result of the winning task
     */
    public static String loadFastestProvider() {
        Concur<String> slow = start(() -> {
            Thread.sleep(1000);
            return "Slow Provider";
        });
        Concur<String> fast = start(() -> "Fast Provider");

        return Concur.race(Arrays.asList(slow, fast));
    }

    /**
     * Demonstrates Concur.any combinator to return the first successful task.
     *
     * @return result of the first successful task
     */
    public static String loadAnyAvailableProvider() {
        Concur<String> failing = start(() -> {
            throw new RuntimeException("Primary provider down");
        });
        Concur<String> backup = start(() -> "Backup Provider");

        return Concur.any(Arrays.asList(failing, backup));
    }

    /**
     * Demonstrates Concur.allSettled to inspect results of all tasks regardless of individual state.
     *
     * @return collection of settled tasks
     */
    public static Collection<Concur<? extends String>> loadSettledSummary() {
        Concur<String> success = start(() -> "OK");
        Concur<String> fail = start(() -> {
            throw new IllegalStateException("Error");
        });
        Concur<String> cancelled = start(() -> {
            Thread.sleep(5000);
            return "Never";
        });
        cancelled.cancel(true);

        return Concur.allSettled(Arrays.asList(success, fail, cancelled));
    }

    /**
     * Demonstrates instance awaitAndCancel to enforce a strict timeout on a task.
     *
     * @param customerId the customer ID
     * @param timeout max duration to wait
     * @return customer profile string
     */
    public static String loadWithStrictTimeout(String customerId, Duration timeout) {
        Concur<String> task = start(() -> "Profile(" + customerId + ")");
        return task.awaitAndCancel(timeout);
    }

    /**
     * Main entry point for standalone execution.
     *
     * @param args command line arguments
     */
    public static void main(String[] args) {
        System.out.println("Customer data: " + loadCustomerData("C123"));
        System.out.println("Custom runtime data: " + loadWithCustomRuntime("C123"));
        System.out.println("Scoped lambda data: " + loadScopedLambda("C123"));
        System.out.println("All services: " + loadAllServices("C123"));
        System.out.println("Fastest provider: " + loadFastestProvider());
        System.out.println("Any available: " + loadAnyAvailableProvider());
        System.out.println("Settled count: " + loadSettledSummary().size());
    }
}
