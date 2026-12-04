package com.lemadane.concur.spring;

import org.springframework.context.i18n.LocaleContext;
import org.springframework.context.i18n.LocaleContextHolder;

import com.lemadane.concur.ConcurDecorator;

/**
 * Concur decorator for Spring LocaleContext propagation.
 */
public final class LocaleConcurTaskDecorator implements ConcurDecorator {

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
