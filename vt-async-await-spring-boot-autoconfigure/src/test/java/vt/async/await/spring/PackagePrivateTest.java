package vt.async.await.spring;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PackagePrivateTest {
    @Test
    void optionalDecoratorLookupHandlesMissingAndInvalidClasses() {
        assertTrue(VtConcurrentAutoConfiguration.isClassPresent("java.lang.String"));
        assertFalse(VtConcurrentAutoConfiguration.isClassPresent("missing.OptionalDependency"));
        assertNull(VtConcurrentAutoConfiguration.loadDecorator(
                LocaleAsyncTaskDecorator.class.getName(), "missing.OptionalDependency"));
        assertNull(VtConcurrentAutoConfiguration.loadDecorator("missing.Decorator", "java.lang.String"));
        assertNull(VtConcurrentAutoConfiguration.loadDecorator("java.lang.String", "java.lang.String"));
        assertInstanceOf(LocaleAsyncTaskDecorator.class, VtConcurrentAutoConfiguration.loadDecorator(
                LocaleAsyncTaskDecorator.class.getName(), "java.lang.String"));
    }

    @Test
    void propertyAccessorsReflectPackagePrivateState() {
        VtConcurrentProperties properties = new VtConcurrentProperties();
        assertTrue(properties.enabled);
        assertEquals("vt-task-", properties.threadNamePrefix);
        assertFalse(properties.propagateRequestContext);
        properties.setEnabled(false);
        properties.setThreadNamePrefix("custom-");
        properties.setPropagateRequestContext(true);
        assertFalse(properties.enabled);
        assertEquals("custom-", properties.threadNamePrefix);
        assertTrue(properties.propagateRequestContext);
        assertFalse(properties.isEnabled());
        assertEquals(properties.threadNamePrefix, properties.getThreadNamePrefix());
        assertTrue(properties.isPropagateRequestContext());
    }
}
