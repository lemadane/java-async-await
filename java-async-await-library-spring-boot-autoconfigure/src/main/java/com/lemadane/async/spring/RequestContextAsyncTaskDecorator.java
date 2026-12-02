package com.lemadane.async.spring;

import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import com.lemadane.async.await.AsyncDecorator;

/**
 * Async decorator for Spring RequestAttributes context propagation.
 *
 * <p><b>Warning:</b> the propagated attributes reference the live HTTP request.
 * A task that outlives the request may access a recycled request object and
 * observe another request's data. Only use this decorator when every
 * request-bound task is awaited before the request completes (e.g. inside an
 * {@code AsyncScope}). It is not part of the default auto-configured
 * decorator unless {@code java.async.propagate-request-context=true}.
 */
public final class RequestContextAsyncTaskDecorator implements AsyncDecorator {

    @Override
    public Runnable decorate(Runnable operation) {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes == null) {
            return operation;
        }
        return () -> {
            RequestAttributes previous = RequestContextHolder.getRequestAttributes();
            RequestContextHolder.setRequestAttributes(attributes);
            try {
                operation.run();
            } finally {
                if (previous != null) {
                    RequestContextHolder.setRequestAttributes(previous);
                } else {
                    RequestContextHolder.resetRequestAttributes();
                }
            }
        };
    }
}
