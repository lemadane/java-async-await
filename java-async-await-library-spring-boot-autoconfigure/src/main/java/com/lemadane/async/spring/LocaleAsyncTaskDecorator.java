package com.lemadane.async.spring;

import org.springframework.context.i18n.LocaleContext;
import org.springframework.context.i18n.LocaleContextHolder;

import com.lemadane.async.await.AsyncDecorator;

/**
 * Async decorator for Spring LocaleContext propagation.
 */
public final class LocaleAsyncTaskDecorator implements AsyncDecorator {

    @Override
    public Runnable decorate(Runnable operation) {
        LocaleContext context = LocaleContextHolder.getLocaleContext();
        return () -> {
            LocaleContext previous = LocaleContextHolder.getLocaleContext();
            LocaleContextHolder.setLocaleContext(context);
            try {
                operation.run();
            } finally {
                LocaleContextHolder.setLocaleContext(previous);
            }
        };
    }
}
