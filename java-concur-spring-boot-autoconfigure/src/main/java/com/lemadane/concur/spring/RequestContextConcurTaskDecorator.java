package com.lemadane.concur.spring;

import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import com.lemadane.concur.ConcurDecorator;

/**
 * Concur decorator for Spring RequestAttributes context propagation.
 *
 * <p><b>Warning:</b> the propagated attributes reference the live HTTP request.
 * A task that outlives the request may access a recycled request object and
 * observe another request's data. Only use this decorator when every
 * request-bound task is awaited before the request completes (e.g. inside an
 * {@code ConcurScope}). It is not part of the default auto-configured
 * decorator unless {@code java.concur.propagate-request-context=true}.
 */
public final class RequestContextConcurTaskDecorator implements ConcurDecorator {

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
