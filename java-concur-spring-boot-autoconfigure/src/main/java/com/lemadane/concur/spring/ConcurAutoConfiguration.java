package com.lemadane.concur.spring;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

import com.lemadane.concur.ConcurDecorator;
import com.lemadane.concur.ConcurRuntime;

import java.util.List;

/**
 * Spring Boot auto-configuration for {@link ConcurRuntime}.
 */
@AutoConfiguration
@ConditionalOnClass(ConcurRuntime.class)
@EnableConfigurationProperties(ConcurProperties.class)
@ConditionalOnProperty(prefix = "java.concur", name = "enabled", havingValue = "true", matchIfMissing = true)
public class ConcurAutoConfiguration {

    static boolean isClassPresent(String className) {
        try {
            Class.forName(className, false, ConcurAutoConfiguration.class.getClassLoader());
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    static ConcurDecorator loadDecorator(String decoratorClassName, String guardClassName) {
        if (isClassPresent(guardClassName)) {
            try {
                return (ConcurDecorator) Class.forName(decoratorClassName)
                        .getDeclaredConstructor()
                        .newInstance();
            } catch (Throwable t) {
                return null;
            }
        }
        return null;
    }

    /**
     * Composes all auto-configured task decorators in deterministic order.
     *
     * @param properties configuration properties
     * @return the composite task decorator
     */
    @Bean
    @ConditionalOnMissingBean(ConcurDecorator.class)
    public ConcurDecorator defaultConcurTaskDecorator(ConcurProperties properties) {
        List<ConcurDecorator> decorators = new java.util.ArrayList<>();

        // 1. Locale context propagation
        ConcurDecorator locale = loadDecorator(
                "com.lemadane.concur.spring.LocaleConcurTaskDecorator",
                "org.springframework.context.i18n.LocaleContextHolder");
        if (locale != null) {
            decorators.add(locale);
        }

        // 2. MDC context propagation
        ConcurDecorator mdc = loadDecorator(
                "com.lemadane.concur.spring.MdcConcurTaskDecorator",
                "org.slf4j.MDC");
        if (mdc != null) {
            decorators.add(mdc);
        }

        // 3. Request context propagation (opt-in: tasks that outlive the HTTP
        // request may otherwise access recycled request objects)
        if (properties.isPropagateRequestContext()) {
            ConcurDecorator request = loadDecorator(
                    "com.lemadane.concur.spring.RequestContextConcurTaskDecorator",
                    "org.springframework.web.context.request.RequestContextHolder");
            if (request != null) {
                decorators.add(request);
            }
        }

        // 4. Security context propagation
        ConcurDecorator security = loadDecorator(
                "com.lemadane.concur.spring.SecurityConcurTaskDecorator",
                "org.springframework.security.core.context.SecurityContextHolder");
        if (security != null) {
            decorators.add(security);
        }

        if (decorators.isEmpty()) {
            return ConcurDecorator.identity();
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
     * Auto-configures an {@link ConcurRuntime} bean if no existing bean is present.
     *
     * @param properties configuration properties
     * @param taskDecorator the resolved ConcurDecorator (either custom or default composite)
     * @return the configured ConcurRuntime bean
     */
    @Bean
    @ConditionalOnMissingBean(ConcurRuntime.class)
    public ConcurRuntime concurRuntime(ConcurProperties properties, ConcurDecorator taskDecorator) {
        return ConcurRuntime.builder()
                .threadNamePrefix(properties.getThreadNamePrefix())
                .taskDecorator(taskDecorator)
                .build();
    }
}
