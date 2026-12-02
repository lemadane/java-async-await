package com.lemadane.async.spring;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

import com.lemadane.async.await.AsyncDecorator;
import com.lemadane.async.await.AsyncRuntime;

import java.util.List;

/**
 * Spring Boot auto-configuration for {@link AsyncRuntime}.
 */
@AutoConfiguration
@ConditionalOnClass(AsyncRuntime.class)
@EnableConfigurationProperties(JavaAsyncProperties.class)
@ConditionalOnProperty(prefix = "java.async", name = "enabled", havingValue = "true", matchIfMissing = true)
public class JavaAsyncAutoConfiguration {

    static boolean isClassPresent(String className) {
        try {
            Class.forName(className, false, JavaAsyncAutoConfiguration.class.getClassLoader());
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    static AsyncDecorator loadDecorator(String decoratorClassName, String guardClassName) {
        if (isClassPresent(guardClassName)) {
            try {
                return (AsyncDecorator) Class.forName(decoratorClassName)
                        .getDeclaredConstructor()
                        .newInstance();
            } catch (Throwable t) {
                return null;
            }
        }
        return null;
    }

    /**
     * Composes all auto-configured AsyncTaskDecorators in deterministic order.
     *
     * @param properties configuration properties
     * @return the composite task decorator
     */
    @Bean
    @ConditionalOnMissingBean(AsyncDecorator.class)
    public AsyncDecorator defaultAsyncTaskDecorator(JavaAsyncProperties properties) {
        List<AsyncDecorator> decorators = new java.util.ArrayList<>();

        // 1. Locale context propagation
        AsyncDecorator locale = loadDecorator(
                "com.lemadane.async.spring.LocaleAsyncTaskDecorator",
                "org.springframework.context.i18n.LocaleContextHolder");
        if (locale != null) {
            decorators.add(locale);
        }

        // 2. MDC context propagation
        AsyncDecorator mdc = loadDecorator(
                "com.lemadane.async.spring.MdcAsyncTaskDecorator",
                "org.slf4j.MDC");
        if (mdc != null) {
            decorators.add(mdc);
        }

        // 3. Request context propagation (opt-in: tasks that outlive the HTTP
        // request may otherwise access recycled request objects)
        if (properties.isPropagateRequestContext()) {
            AsyncDecorator request = loadDecorator(
                    "com.lemadane.async.spring.RequestContextAsyncTaskDecorator",
                    "org.springframework.web.context.request.RequestContextHolder");
            if (request != null) {
                decorators.add(request);
            }
        }

        // 4. Security context propagation
        AsyncDecorator security = loadDecorator(
                "com.lemadane.async.spring.SecurityAsyncTaskDecorator",
                "org.springframework.security.core.context.SecurityContextHolder");
        if (security != null) {
            decorators.add(security);
        }

        if (decorators.isEmpty()) {
            return AsyncDecorator.identity();
        }

        return operation -> {
            Runnable current = operation;
            for (int i = decorators.size() - 1; i >= 0; i--) {
                current = decorators.get(i).decorate(current);
            }
            return current;
        };
    }

    /**
     * Auto-configures an {@link AsyncRuntime} bean if no existing bean is present.
     *
     * @param properties configuration properties
     * @param taskDecorator the resolved AsyncDecorator (either custom or default composite)
     * @return the configured AsyncRuntime bean
     */
    @Bean
    @ConditionalOnMissingBean(AsyncRuntime.class)
    public AsyncRuntime asyncRuntime(JavaAsyncProperties properties, AsyncDecorator taskDecorator) {
        return AsyncRuntime.builder()
                .threadNamePrefix(properties.getThreadNamePrefix())
                .taskDecorator(taskDecorator)
                .build();
    }
}
