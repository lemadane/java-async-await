package example.booking;

import org.springframework.stereotype.Service;

import com.lemadane.concur.Concur;
import com.lemadane.concur.ConcurRuntime;
import com.lemadane.concur.ConcurScope;

import java.time.Duration;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

/**
 * Spring service demonstrating Java Concur combinators in a Spring Boot environment.
 */
@Service
public final class DashboardService {

    final ConcurRuntime concurRuntime;

    /**
     * Constructor injecting autoconfigured ConcurRuntime.
     *
     * @param concurRuntime the spring-managed ConcurRuntime
     */
    public DashboardService(ConcurRuntime concurRuntime) {
        this.concurRuntime = concurRuntime;
    }

    /**
     * Loads dashboard data concurrently using scope.
     *
     * @param customerId the customer ID
     * @return the dashboard data
     */
    public Dashboard load(String customerId) {
        try (ConcurScope scope = this.concurRuntime.scope()) {
            Concur<String> customerTask = scope.start(
                    "load-customer",
                    () -> "Customer(" + customerId + ")"
            );

            Concur<List<String>> ordersTask = scope.start(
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
     * Demonstrates Concur.scoped functional lambda wrapper in Spring.
     *
     * @param customerId customer ID
     * @return customer payload
     */
    public String loadScopedLambda(String customerId) {
        return Concur.scoped(scope -> {
            Concur<String> task = scope.start(() -> "Customer(" + customerId + ")");
            return task.await();
        });
    }

    /**
     * Demonstrates task.onComplete callback registration.
     *
     * @param customerId customer ID
     * @param callback completion listener
     * @return customer payload
     */
    public String loadWithCallback(String customerId, Runnable callback) {
        Concur<String> task = this.concurRuntime.start(() -> "Customer(" + customerId + ")");
        task.onComplete(callback);
        return task.await();
    }

    /**
     * Demonstrates creating and manually starting an unstarted task.
     *
     * @param customerId customer ID
     * @return customer payload
     */
    public String loadLazyTask(String customerId) {
        Concur<String> unstarted = this.concurRuntime.createUnstartedTask("lazy", () -> "Customer(" + customerId + ")");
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
        try (ConcurScope scope = this.concurRuntime.scope()) {
            Concur<String> t1 = scope.start(() -> "Customer(" + customerId + ")");
            Concur<String> t2 = scope.start(() -> "Orders(" + customerId + ")");
            return scope.all(Arrays.asList(t1, t2));
        }
    }

    /**
     * Loads fastest recommendation using scope.race.
     *
     * @return fastest recommendation response
     */
    public String loadFastestRecommendation() {
        try (ConcurScope scope = this.concurRuntime.scope()) {
            Concur<String> slow = scope.start(() -> {
                Thread.sleep(1000);
                return "Slow ML Model";
            });
            Concur<String> fast = scope.start(() -> "Fast Rules Engine");
            return scope.race(Arrays.asList(slow, fast));
        }
    }

    /**
     * Loads first available payment gateway using scope.any.
     *
     * @return first successful gateway result
     */
    public String loadAnyPaymentGateway() {
        try (ConcurScope scope = this.concurRuntime.scope()) {
            Concur<String> primary = scope.start(() -> {
                throw new RuntimeException("Primary Gateway Timeout");
            });
            Concur<String> secondary = scope.start(() -> "Secondary Gateway OK");
            return scope.any(Arrays.asList(primary, secondary));
        }
    }

    /**
     * Loads settled audit tasks using scope.allSettled.
     *
     * @return collection of settled tasks
     */
    public Collection<Concur<? extends String>> loadSettledAudit() {
        try (ConcurScope scope = this.concurRuntime.scope()) {
            Concur<String> t1 = scope.start(() -> "Audit-Log-1");
            Concur<String> t2 = scope.start(() -> {
                throw new IllegalStateException("Audit-Log-2-Failed");
            });
            return scope.allSettled(Arrays.asList(t1, t2));
        }
    }

    /**
     * Awaits task with strict timeout and cancels on expiration.
     *
     * @param customerId customer ID
     * @param timeout duration timeout
     * @return customer profile string
     */
    public String loadWithTimeoutAndCancel(String customerId, Duration timeout) {
        try (ConcurScope scope = this.concurRuntime.scope()) {
            Concur<String> task = scope.start(() -> "Customer(" + customerId + ")");
            return task.awaitAndCancel(timeout);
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
