package com.lemadane.async.spring;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PackagePrivateTest {
    @Test
    void optionalDecoratorLookupHandlesMissingAndInvalidClasses() {
        assertTrue(JavaAsyncAutoConfiguration.isClassPresent("java.lang.String"));
        assertFalse(JavaAsyncAutoConfiguration.isClassPresent("missing.OptionalDependency"));
        assertNull(JavaAsyncAutoConfiguration.loadDecorator(
                LocaleAsyncTaskDecorator.class.getName(), "missing.OptionalDependency"));
        assertNull(JavaAsyncAutoConfiguration.loadDecorator("missing.Decorator", "java.lang.String"));
        assertNull(JavaAsyncAutoConfiguration.loadDecorator("java.lang.String", "java.lang.String"));
        assertInstanceOf(LocaleAsyncTaskDecorator.class, JavaAsyncAutoConfiguration.loadDecorator(
                LocaleAsyncTaskDecorator.class.getName(), "java.lang.String"));
    }

    @Test
    void propertyAccessorsReflectPackagePrivateState() {
        JavaAsyncProperties properties = new JavaAsyncProperties();
        assertTrue(properties.enabled);
        assertEquals("java-async-", properties.threadNamePrefix);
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
