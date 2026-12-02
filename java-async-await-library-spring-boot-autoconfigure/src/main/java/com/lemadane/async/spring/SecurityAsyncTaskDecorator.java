package com.lemadane.async.spring;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

import com.lemadane.async.await.AsyncDecorator;

/**
 * Async decorator for Spring Security SecurityContext propagation.
 *
 * <p>Each decorated task receives its own {@link SecurityContext} copy holding
 * the captured {@link Authentication}. Sharing one mutable context instance
 * across concurrent tasks would let a task that re-authenticates or clears its
 * context affect sibling tasks and the submitting thread.
 */
public final class SecurityAsyncTaskDecorator implements AsyncDecorator {

    @Override
    public Runnable decorate(Runnable operation) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return () -> {
            SecurityContext previous = SecurityContextHolder.getContext();
            if (authentication != null) {
                SecurityContext copy = SecurityContextHolder.createEmptyContext();
                copy.setAuthentication(authentication);
                SecurityContextHolder.setContext(copy);
            } else {
                SecurityContextHolder.clearContext();
            }
            try {
                operation.run();
            } finally {
                if (previous != null) {
                    SecurityContextHolder.setContext(previous);
                } else {
                    SecurityContextHolder.clearContext();
                }
            }
        };
    }
}
