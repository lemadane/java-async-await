package example.booking;

import org.springframework.stereotype.Service;

import com.lemadane.async.await.Async;
import com.lemadane.async.await.AsyncRuntime;
import com.lemadane.async.await.AsyncScope;

import java.time.Duration;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

/**
 * Spring service demonstrating The Java Async Await Library combinators in a Spring Boot environment.
 */
@Service
public final class DashboardService {

    final AsyncRuntime asyncRuntime;

    /**
     * Constructor injecting autoconfigured AsyncRuntime.
     *
     * @param asyncRuntime the spring-managed AsyncRuntime
     */
    public DashboardService(AsyncRuntime asyncRuntime) {
        this.asyncRuntime = asyncRuntime;
    }

    /**
     * Loads dashboard data concurrently using scope.
     *
     * @param customerId the customer ID
     * @return the dashboard data
     */
    public Dashboard load(String customerId) {
        try (AsyncScope scope = this.asyncRuntime.scope()) {
            Async<String> customerTask = scope.start(
                    "load-customer",
                    () -> "Customer(" + customerId + ")"
            );

            Async<List<String>> ordersTask = scope.start(
                    "load-orders",
                    () -> List.of("Order-1", "Order-2")
            );

            return new Dashboard(
                    customerTask.await(),
                    ordersTask.await()
            );
        }
    }

    /**
     * Demonstrates Async.scoped functional lambda wrapper in Spring.
     *
     * @param customerId customer ID
     * @return customer payload
     */
    public String loadScopedLambda(String customerId) {
        return Async.scoped(scope -> {
            Async<String> async = scope.start(() -> "Customer(" + customerId + ")");
            return async.await();
        });
    }

    /**
     * Demonstrates async.onComplete callback registration.
     *
     * @param customerId customer ID
     * @param callback completion listener
     * @return customer payload
     */
    public String loadWithCallback(String customerId, Runnable callback) {
        Async<String> async = this.asyncRuntime.start(() -> "Customer(" + customerId + ")");
        async.onComplete(callback);
        return async.await();
    }

    /**
     * Demonstrates creating and manually starting an unstarted async.
     *
     * @param customerId customer ID
     * @return customer payload
     */
    public String loadLazyTask(String customerId) {
        Async<String> unstarted = this.asyncRuntime.createUnstartedTask("lazy", () -> "Customer(" + customerId + ")");
        unstarted.start();
        return unstarted.await();
    }

    /**
     * Loads multiple service details using scope.all.
     *
     * @param customerId the customer ID
     * @return list of service responses
     */
    public List<String> loadAll(String customerId) {
        try (AsyncScope scope = this.asyncRuntime.scope()) {
            Async<String> t1 = scope.start(() -> "Customer(" + customerId + ")");
            Async<String> t2 = scope.start(() -> "Orders(" + customerId + ")");
            return scope.all(Arrays.asList(t1, t2));
        }
    }

    /**
     * Loads fastest recommendation using scope.race.
     *
     * @return fastest recommendation response
     */
    public String loadFastestRecommendation() {
        try (AsyncScope scope = this.asyncRuntime.scope()) {
            Async<String> slow = scope.start(() -> {
                Thread.sleep(1000);
                return "Slow ML Model";
            });
            Async<String> fast = scope.start(() -> "Fast Rules Engine");
            return scope.race(Arrays.asList(slow, fast));
        }
    }

    /**
     * Loads first available payment gateway using scope.any.
     *
     * @return first successful gateway result
     */
    public String loadAnyPaymentGateway() {
        try (AsyncScope scope = this.asyncRuntime.scope()) {
            Async<String> primary = scope.start(() -> {
                throw new RuntimeException("Primary Gateway Timeout");
            });
            Async<String> secondary = scope.start(() -> "Secondary Gateway OK");
            return scope.any(Arrays.asList(primary, secondary));
        }
    }

    /**
     * Loads settled audit asyncs using scope.allSettled.
     *
     * @return collection of settled asyncs
     */
    public Collection<Async<? extends String>> loadSettledAudit() {
        try (AsyncScope scope = this.asyncRuntime.scope()) {
            Async<String> t1 = scope.start(() -> "Audit-Log-1");
            Async<String> t2 = scope.start(() -> {
                throw new IllegalStateException("Audit-Log-2-Failed");
            });
            return scope.allSettled(Arrays.asList(t1, t2));
        }
    }

    /**
     * Awaits async with strict timeout and cancels on expiration.
     *
     * @param customerId customer ID
     * @param timeout duration timeout
     * @return customer profile string
     */
    public String loadWithTimeoutAndCancel(String customerId, Duration timeout) {
        try (AsyncScope scope = this.asyncRuntime.scope()) {
            Async<String> async = scope.start(() -> "Customer(" + customerId + ")");
            return async.awaitAndCancel(timeout);
        }
    }

    /**
     * Record representing Dashboard state.
     *
     * @param customer customer info
     * @param orders list of orders
     */
    public record Dashboard(String customer, List<String> orders) {}
}
