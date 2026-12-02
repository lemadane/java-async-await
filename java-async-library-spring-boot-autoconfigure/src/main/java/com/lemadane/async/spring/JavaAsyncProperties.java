package com.lemadane.async.spring;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for virtual-thread concurrent async/await integration.
 */
@ConfigurationProperties("java.async")
public final class JavaAsyncProperties {

    /**
     * Whether to enable virtual-thread concurrent auto-configuration.
     */
    boolean enabled = true;

    /**
     * Virtual thread name prefix for the auto-configured AsyncRuntime.
     */
    String threadNamePrefix = "java-async-";

    /**
     * Whether to propagate RequestAttributes to async tasks. Disabled by default
     * because a task that outlives the originating HTTP request may access a
     * recycled request object. Only enable when all request-bound tasks are
     * awaited within the request (e.g. via an AsyncScope).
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
