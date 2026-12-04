package com.lemadane.concur.spring;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.lemadane.concur.Concur;
import com.lemadane.concur.ConcurDecorator;
import com.lemadane.concur.ConcurRuntime;

import static org.assertj.core.api.Assertions.assertThat;

class ConcurAutoConfigurationTest {

    final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ConcurAutoConfiguration.class));

    @Test
    void usesVirtualThreadsEvenWhenSpringVirtualThreadsAreDisabled() {
        contextRunner.withPropertyValues("spring.threads.virtual.enabled=false")
                .run(context -> {
                    ConcurRuntime runtime = context.getBean(ConcurRuntime.class);
                    assertThat(runtime.start(() -> Thread.currentThread().isVirtual()).await()).isTrue();
                });
    }

    @Test
    void createsDefaultConcurRuntimeBean() {
        contextRunner.run(context -> {
            assertThat(context).hasSingleBean(ConcurRuntime.class);
            ConcurRuntime runtime = context.getBean(ConcurRuntime.class);
            Concur<String> task = runtime.start(() -> Thread.currentThread().getName());
            assertThat(task.await()).startsWith("java-concur-");
        });
    }

    @Test
    void respectsCustomThreadNamePrefixProperty() {
        contextRunner
                .withPropertyValues("java.concur.thread-name-prefix=custom-prefix-")
                .run(context -> {
                    assertThat(context).hasSingleBean(ConcurRuntime.class);
                    ConcurRuntime runtime = context.getBean(ConcurRuntime.class);
                    Concur<String> task = runtime.start(() -> Thread.currentThread().getName());
                    assertThat(task.await()).startsWith("custom-prefix-");
                });
    }

    @Test
    void appliesCustomConcurTaskDecoratorBean() {
        contextRunner
                .withUserConfiguration(CustomDecoratorConfiguration.class)
                .run(context -> {
                    assertThat(context).hasSingleBean(ConcurRuntime.class);
                    ConcurRuntime runtime = context.getBean(ConcurRuntime.class);
                    Concur<String> task = runtime.start(() -> CustomDecoratorConfiguration.TEST_VALUE.get());
                    assertThat(task.await()).isEqualTo("decorated");
                });
    }

    @Test
    void backsOffWhenCustomConcurRuntimeBeanProvided() {
        contextRunner
                .withUserConfiguration(CustomRuntimeConfiguration.class)
                .run(context -> {
                    assertThat(context).hasSingleBean(ConcurRuntime.class);
                    assertThat(context.getBean(ConcurRuntime.class)).isSameAs(CustomRuntimeConfiguration.CUSTOM_RUNTIME);
                });
    }

    @Test
    void canBeDisabledViaProperty() {
        contextRunner
                .withPropertyValues("java.concur.enabled=false")
                .run(context -> {
                    assertThat(context).doesNotHaveBean(ConcurRuntime.class);
                });
    }

    @Configuration(proxyBeanMethods = false)
    static class CustomDecoratorConfiguration {
        static final ThreadLocal<String> TEST_VALUE = new ThreadLocal<>();

        @Bean
        ConcurDecorator taskDecorator() {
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
        static final ConcurRuntime CUSTOM_RUNTIME = ConcurRuntime.builder().threadNamePrefix("custom-").build();

        @Bean
        ConcurRuntime concurRuntime() {
            return CUSTOM_RUNTIME;
        }
    }
}
