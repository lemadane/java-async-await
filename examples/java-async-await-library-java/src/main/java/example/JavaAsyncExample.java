package example;

import static com.lemadane.async.await.Async.start;

import java.time.Duration;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

import com.lemadane.async.await.Async;
import com.lemadane.async.await.AsyncRuntime;
import com.lemadane.async.await.AsyncScope;

/**
 * Example demonstrating usages of The Java Async Await Library combinator APIs and helper utilities.
 */
public class JavaAsyncExample {

    /**
     * Loads customer data sequentially using Async.start and instance await.
     *
     * @param customerId the customer ID
     * @return combined customer data
     */
    public static String loadCustomerData(String customerId) {
        Async<String> profileTask = start("profile-task", () -> "Profile(" + customerId + ")");
        Async<String> ordersTask = start("orders-task", () -> "Orders(" + customerId + ")");

        return profileTask.await() + " + " + ordersTask.await();
    }

    /**
     * Loads customer data within a custom AsyncRuntime and AsyncScope.
     *
     * @param customerId the customer ID
     * @return combined customer data
     */
    public static String loadWithCustomRuntime(String customerId) {
        AsyncRuntime customRuntime = AsyncRuntime.builder()
                .threadNamePrefix("booking-task-")
                .build();

        try (AsyncScope scope = customRuntime.scope()) {
            Async<String> customerTask = scope.start("load-customer", () -> "Customer(" + customerId + ")");
            Async<String> pointsTask = scope.start("load-points", () -> "Points(100)");

            return customerTask.await() + " + " + pointsTask.await();
        }
    }

    /**
     * Demonstrates Async.scoped functional lambda wrapper.
     *
     * @param customerId the customer ID
     * @return customer profile string
     */
    public static String loadScopedLambda(String customerId) {
        return Async.scoped(scope -> {
            Async<String> profileTask = scope.start("load-profile", () -> "Profile(" + customerId + ")");
            return profileTask.await();
        });
    }

    /**
     * Demonstrates async.onComplete callback registration.
     *
     * @param customerId customer ID
     * @param callback completion listener
     * @return profile string
     */
    public static String loadWithOnCompleteCallback(String customerId, Runnable callback) {
        Async<String> async = start(() -> "Profile(" + customerId + ")");
        async.onComplete(callback);
        return async.await();
    }

    /**
     * Demonstrates creating an unstarted async and starting it explicitly.
     *
     * @param customerId customer ID
     * @return profile string
     */
    public static String loadUnstartedTask(String customerId) {
        AsyncRuntime runtime = AsyncRuntime.builder().build();
        Async<String> unstarted = runtime.createUnstartedTask("lazy-task", () -> "LazyProfile(" + customerId + ")");
        unstarted.start();
        return unstarted.await();
    }

    /**
     * Demonstrates Async.all combinator to await all asyncs concurrently.
     *
     * @param customerId the customer ID
     * @return list of results from all asyncs
     */
    public static List<String> loadAllServices(String customerId) {
        Async<String> p1 = start(() -> "Profile(" + customerId + ")");
        Async<String> p2 = start(() -> "Orders(" + customerId + ")");
        Async<String> p3 = start(() -> "Preferences(" + customerId + ")");

        return Async.all(Arrays.asList(p1, p2, p3));
    }

    /**
     * Demonstrates Async.race combinator to return whichever async settles first.
     *
     * @return the result of the winning async
     */
    public static String loadFastestProvider() {
        Async<String> slow = start(() -> {
            Thread.sleep(1000);
            return "Slow Provider";
        });
        Async<String> fast = start(() -> "Fast Provider");

        return Async.race(Arrays.asList(slow, fast));
    }

    /**
     * Demonstrates Async.any combinator to return the first successful async.
     *
     * @return result of the first successful async
     */
    public static String loadAnyAvailableProvider() {
        Async<String> failing = start(() -> {
            throw new RuntimeException("Primary provider down");
        });
        Async<String> backup = start(() -> "Backup Provider");

        return Async.any(Arrays.asList(failing, backup));
    }

    /**
     * Demonstrates Async.allSettled to inspect results of all asyncs regardless of individual state.
     *
     * @return collection of settled asyncs
     */
    public static Collection<Async<? extends String>> loadSettledSummary() {
        Async<String> success = start(() -> "OK");
        Async<String> fail = start(() -> {
            throw new IllegalStateException("Error");
        });
        Async<String> cancelled = start(() -> {
            Thread.sleep(5000);
            return "Never";
        });
        cancelled.cancel(true);

        return Async.allSettled(Arrays.asList(success, fail, cancelled));
    }

    /**
     * Demonstrates instance awaitAndCancel to enforce a strict timeout on an async.
     *
     * @param customerId the customer ID
     * @param timeout max duration to wait
     * @return customer profile string
     */
    public static String loadWithStrictTimeout(String customerId, Duration timeout) {
        Async<String> async = start(() -> "Profile(" + customerId + ")");
        return async.awaitAndCancel(timeout);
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
