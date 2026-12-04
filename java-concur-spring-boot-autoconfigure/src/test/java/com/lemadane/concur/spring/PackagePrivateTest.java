package com.lemadane.concur.spring;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PackagePrivateTest {
    @Test
    void optionalDecoratorLookupHandlesMissingAndInvalidClasses() {
        assertTrue(ConcurAutoConfiguration.isClassPresent("java.lang.String"));
        assertFalse(ConcurAutoConfiguration.isClassPresent("missing.OptionalDependency"));
        assertNull(ConcurAutoConfiguration.loadDecorator(
                LocaleConcurTaskDecorator.class.getName(), "missing.OptionalDependency"));
        assertNull(ConcurAutoConfiguration.loadDecorator("missing.Decorator", "java.lang.String"));
        assertNull(ConcurAutoConfiguration.loadDecorator("java.lang.String", "java.lang.String"));
        assertInstanceOf(LocaleConcurTaskDecorator.class, ConcurAutoConfiguration.loadDecorator(
                LocaleConcurTaskDecorator.class.getName(), "java.lang.String"));
    }

    @Test
    void propertyAccessorsReflectPackagePrivateState() {
        ConcurProperties properties = new ConcurProperties();
        assertTrue(properties.enabled);
        assertEquals("java-concur-", properties.threadNamePrefix);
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
