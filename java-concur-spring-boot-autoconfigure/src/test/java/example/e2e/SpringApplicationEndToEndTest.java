package example.e2e;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import com.lemadane.concur.spring.ConcurAutoConfiguration;
import com.lemadane.concur.*;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

/** Real Spring bean wiring and worker execution, invoked as an application service. */
@Tag("e2e")
@Timeout(20)
class SpringApplicationEndToEndTest {
    final ApplicationContextRunner application = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ConcurAutoConfiguration.class))
            .withUserConfiguration(Application.class)
            .withPropertyValues("java.concur.thread-name-prefix=orders-");

    record Context(String principal, String trace, Locale locale, Object requestId) {}

    static Context currentContext() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        var request = RequestContextHolder.getRequestAttributes();
        return new Context(auth == null ? null : auth.getName(), MDC.get("trace"),
                LocaleContextHolder.getLocale(), request == null ? null : request.getAttribute("id", 0));
    }

    static void install(String id, Locale locale) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(id, "unused"));
        MDC.put("trace", id);
        LocaleContextHolder.setLocale(locale);
        RequestContextHolder.setRequestAttributes(new RequestContext(id));
    }

    static void clear() {
        SecurityContextHolder.clearContext(); MDC.clear();
        LocaleContextHolder.resetLocaleContext(); RequestContextHolder.resetRequestAttributes();
    }

    /** A request-scoped store whose lifetime is owned by the calling application. */
    static final class RequestContext implements RequestAttributes {
        final Map<String, Object> values = new ConcurrentHashMap<>();
        RequestContext(String id) { values.put("id", id); }
        @Override public Object getAttribute(String name, int scope) { return values.get(name); }
        @Override public void setAttribute(String name, Object value, int scope) { values.put(name, value); }
        @Override public void removeAttribute(String name, int scope) { values.remove(name); }
        @Override public String[] getAttributeNames(int scope) { return values.keySet().toArray(String[]::new); }
        @Override public void registerDestructionCallback(String name, Runnable callback, int scope) {}
        @Override public Object resolveReference(String key) { return null; }
        @Override public String getSessionId() { return values.get("id").toString(); }
        @Override public Object getSessionMutex() { return this; }
    }

    static final class OrderService {
        final ConcurRuntime runtime;
        OrderService(ConcurRuntime runtime) { this.runtime = runtime; }
        List<Context> placeOrder(CyclicBarrier concurrentRequests) {
            try (ConcurScope request = runtime.scope()) {
                Concur<Context> inventory = request.start("inventory", () -> {
                    concurrentRequests.await(5, TimeUnit.SECONDS);
                    return currentContext();
                });
                Concur<Context> billing = request.start("billing", SpringApplicationEndToEndTest::currentContext);
                return request.all(List.of(inventory, billing));
            }
        }
        Context mutateWorkerContext(boolean fail) {
            return runtime.start("mutation", () -> {
                Context captured = currentContext();
                install("worker-changed", Locale.JAPANESE);
                if (fail) throw new IllegalStateException("billing unavailable");
                return captured;
            }).await();
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class Application {
        @Bean OrderService orders(ConcurRuntime runtime) { return new OrderService(runtime); }
    }

    @Configuration(proxyBeanMethods = false)
    static class ReusedWorker {
        @Bean(destroyMethod = "shutdownNow")
        ExecutorService worker() { return Executors.newSingleThreadExecutor(); }
        @Bean ConcurRuntime runtime(ExecutorService worker, ConcurDecorator decorator) {
            return ConcurRuntime.builder().executorService(worker, false).taskDecorator(decorator).build();
        }
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void concurrentOrdersPropagateAndIsolateCallerContext(boolean propagateRequest) {
        application.withPropertyValues("java.concur.propagate-request-context=" + propagateRequest).run(context -> {
            assertNull(context.getStartupFailure());
            OrderService service = context.getBean(OrderService.class);
            CyclicBarrier concurrentRequests = new CyclicBarrier(8);
            try (ExecutorService clients = Executors.newVirtualThreadPerTaskExecutor()) {
                List<Future<List<Context>>> responses = new ArrayList<>();
                for (int i = 0; i < 8; i++) {
                    String id = "customer-" + i;
                    Locale locale = i % 2 == 0 ? Locale.FRENCH : Locale.GERMAN;
                    responses.add(clients.submit(() -> {
                        install(id, locale);
                        try {
                            List<Context> result = service.placeOrder(concurrentRequests);
                            assertEquals(new Context(id, id, locale, id), currentContext());
                            return result;
                        } finally { clear(); }
                    }));
                }
                for (int i = 0; i < responses.size(); i++) {
                    String id = "customer-" + i;
                    Context expected = new Context(id, id, i % 2 == 0 ? Locale.FRENCH : Locale.GERMAN,
                            propagateRequest ? id : null);
                    assertEquals(List.of(expected, expected), responses.get(i).get(8, TimeUnit.SECONDS));
                }
            }
            assertTrue(service.runtime.start(() -> Thread.currentThread().getName()).await()
                    .startsWith("orders-"));
        });
    }

    @Test
    void securityChangesInOneChildDoNotAlterSiblingOrCaller() {
        application.run(context -> {
            install("customer", Locale.CANADA);
            try (ConcurScope request = context.getBean(ConcurRuntime.class).scope()) {
                CountDownLatch changed = new CountDownLatch(1);
                Concur<String> mutation = request.start(() -> {
                    SecurityContextHolder.getContext().setAuthentication(
                            new UsernamePasswordAuthenticationToken("child", "unused"));
                    changed.countDown();
                    return SecurityContextHolder.getContext().getAuthentication().getName();
                });
                Concur<String> sibling = request.start(() -> {
                    assertTrue(changed.await(3, TimeUnit.SECONDS));
                    return SecurityContextHolder.getContext().getAuthentication().getName();
                });
                assertEquals(List.of("child", "customer"), request.all(List.of(mutation, sibling)));
                assertEquals("customer", currentContext().principal());
            } finally { clear(); }
        });
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void reusedWorkerRestoresAllContextsAfterSuccessAndFailure(boolean fail) {
        application.withUserConfiguration(ReusedWorker.class)
                .withPropertyValues("java.concur.propagate-request-context=true").run(context -> {
                    ExecutorService worker = context.getBean(ExecutorService.class);
                    OrderService service = context.getBean(OrderService.class);
                    worker.submit(() -> install("worker-baseline", Locale.ITALIAN)).get(3, TimeUnit.SECONDS);
                    install("request", Locale.KOREAN);
                    try {
                        if (fail) assertThrows(IllegalStateException.class, () -> service.mutateWorkerContext(true));
                        else assertEquals(new Context("request", "request", Locale.KOREAN, "request"),
                                service.mutateWorkerContext(false));
                        assertEquals(new Context("request", "request", Locale.KOREAN, "request"), currentContext());
                        assertEquals(new Context("worker-baseline", "worker-baseline", Locale.ITALIAN, "worker-baseline"),
                                worker.submit(SpringApplicationEndToEndTest::currentContext).get(3, TimeUnit.SECONDS));
                    } finally {
                        clear();
                        worker.submit(SpringApplicationEndToEndTest::clear).get(3, TimeUnit.SECONDS);
                    }
                    Context empty = service.runtime.start(SpringApplicationEndToEndTest::currentContext).await();
                    assertNull(empty.principal()); assertNull(empty.trace()); assertNull(empty.requestId());
                });
    }

    @Test
    void applicationContextShutdownCancelsAnInFlightOrder() {
        AtomicBoolean interrupted = new AtomicBoolean();
        CountDownLatch exited = new CountDownLatch(1);
        var taskRef = new java.util.concurrent.atomic.AtomicReference<Concur<String>>();
        var runtimeRef = new java.util.concurrent.atomic.AtomicReference<ConcurRuntime>();
        application.run(context -> {
            ConcurRuntime runtime = context.getBean(OrderService.class).runtime;
            runtimeRef.set(runtime);
            CountDownLatch entered = new CountDownLatch(1);
            taskRef.set(runtime.start("unfinished-order", () -> {
                entered.countDown();
                try { new CountDownLatch(1).await(); return "unreachable"; }
                catch (InterruptedException e) { interrupted.set(true); throw e; }
                finally { exited.countDown(); }
            }));
            assertTrue(entered.await(3, TimeUnit.SECONDS));
        });
        assertTrue(runtimeRef.get().isShutdown());
        assertTrue(taskRef.get().isCancelled());
        assertThrows(CancellationException.class, taskRef.get()::await);
        try { assertTrue(exited.await(3, TimeUnit.SECONDS)); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); fail(e); }
        assertTrue(interrupted.get());
    }
}
