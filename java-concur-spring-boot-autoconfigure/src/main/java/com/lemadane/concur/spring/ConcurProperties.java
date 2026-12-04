package com.lemadane.concur.spring;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for virtual-thread concurrent Java Concur integration.
 */
@ConfigurationProperties("java.concur")
public final class ConcurProperties {

    /**
     * Whether to enable the starter's bean auto-configuration (enabled by default).
     * This does not select the thread type: library tasks always use virtual
     * threads, independently of spring.threads.virtual.enabled.
     */
    boolean enabled = true;

    /**
     * Virtual thread name prefix for the auto-configured ConcurRuntime.
     */
    String threadNamePrefix = "java-concur-";

    /**
     * Whether to propagate RequestAttributes to concurrent tasks. Disabled by default
     * because a task that outlives the originating HTTP request may access a
     * recycled request object. Only enable when all request-bound tasks are
     * awaited within the request (e.g. via a ConcurScope).
     */
    boolean propagateRequestContext = false;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getThreadNamePrefix() {
        return threadNamePrefix;
    }

    public void setThreadNamePrefix(String threadNamePrefix) {
        this.threadNamePrefix = threadNamePrefix;
    }

    public boolean isPropagateRequestContext() {
        return propagateRequestContext;
    }

    public void setPropagateRequestContext(boolean propagateRequestContext) {
        this.propagateRequestContext = propagateRequestContext;
    }
}
