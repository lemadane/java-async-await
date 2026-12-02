package com.lemadane.async.spring;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.lemadane.async.await.Async;
import com.lemadane.async.await.AsyncDecorator;
import com.lemadane.async.await.AsyncRuntime;

import static org.assertj.core.api.Assertions.assertThat;

class JavaAsyncAutoConfigurationTest {

    final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(JavaAsyncAutoConfiguration.class));

    @Test
    void createsDefaultAsyncRuntimeBean() {
        contextRunner.run(context -> {
            assertThat(context).hasSingleBean(AsyncRuntime.class);
            AsyncRuntime runtime = context.getBean(AsyncRuntime.class);
            Async<String> task = runtime.start(() -> Thread.currentThread().getName());
            assertThat(task.await()).startsWith("java-async-");
        });
    }

    @Test
    void respectsCustomThreadNamePrefixProperty() {
        contextRunner
                .withPropertyValues("java.async.thread-name-prefix=custom-prefix-")
                .run(context -> {
                    assertThat(context).hasSingleBean(AsyncRuntime.class);
                    AsyncRuntime runtime = context.getBean(AsyncRuntime.class);
                    Async<String> task = runtime.start(() -> Thread.currentThread().getName());
                    assertThat(task.await()).startsWith("custom-prefix-");
                });
    }

    @Test
    void appliesCustomAsyncTaskDecoratorBean() {
        contextRunner
                .withUserConfiguration(CustomDecoratorConfiguration.class)
                .run(context -> {
                    assertThat(context).hasSingleBean(AsyncRuntime.class);
                    AsyncRuntime runtime = context.getBean(AsyncRuntime.class);
                    Async<String> task = runtime.start(() -> CustomDecoratorConfiguration.TEST_VALUE.get());
                    assertThat(task.await()).isEqualTo("decorated");
                });
    }

    @Test
    void backsOffWhenCustomAsyncRuntimeBeanProvided() {
        contextRunner
                .withUserConfiguration(CustomRuntimeConfiguration.class)
                .run(context -> {
                    assertThat(context).hasSingleBean(AsyncRuntime.class);
                    assertThat(context.getBean(AsyncRuntime.class)).isSameAs(CustomRuntimeConfiguration.CUSTOM_RUNTIME);
                });
    }

    @Test
    void canBeDisabledViaProperty() {
        contextRunner
                .withPropertyValues("java.async.enabled=false")
                .run(context -> {
                    assertThat(context).doesNotHaveBean(AsyncRuntime.class);
                });
    }

    @Configuration(proxyBeanMethods = false)
    static class CustomDecoratorConfiguration {
        static final ThreadLocal<String> TEST_VALUE = new ThreadLocal<>();

        @Bean
        AsyncDecorator taskDecorator() {
            return runnable -> () -> {
                TEST_VALUE.set("decorated");
                try {
                    runnable.run();
                } finally {
                    TEST_VALUE.remove();
                }
            };
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class CustomRuntimeConfiguration {
        static final AsyncRuntime CUSTOM_RUNTIME = AsyncRuntime.builder().threadNamePrefix("custom-").build();

        @Bean
        AsyncRuntime asyncRuntime() {
            return CUSTOM_RUNTIME;
        }
    }
}
