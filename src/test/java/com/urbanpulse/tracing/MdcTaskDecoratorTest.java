package com.urbanpulse.tracing;

import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class MdcTaskDecoratorTest {

    @Test
    void copiesTheCallersIdToThePoolThreadAndCleansUp() throws Exception {
        ExecutorService pool = Executors.newSingleThreadExecutor();
        MdcTaskDecorator decorator = new MdcTaskDecorator();
        AtomicReference<String> seen = new AtomicReference<>();
        AtomicReference<String> afterwards = new AtomicReference<>("not checked");
        try {
            MDC.put(CorrelationId.MDC_KEY, "request-1");
            pool.submit(decorator.decorate(() -> seen.set(MDC.get(CorrelationId.MDC_KEY)))).get(5, TimeUnit.SECONDS);
            MDC.clear();

            // The same pool thread, undecorated: no id left over from the previous task.
            pool.submit(() -> afterwards.set(MDC.get(CorrelationId.MDC_KEY))).get(5, TimeUnit.SECONDS);
        } finally {
            MDC.clear();
            pool.shutdownNow();
        }
        assertThat(seen.get()).isEqualTo("request-1");
        assertThat(afterwards.get()).isNull();
    }
}
