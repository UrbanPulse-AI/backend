package com.urbanpulse.service;

import com.sun.net.httpserver.HttpServer;
import com.urbanpulse.model.Category;
import com.urbanpulse.model.Complaint;
import com.urbanpulse.model.Status;
import com.urbanpulse.repository.ComplaintRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Escalation is claimed atomically (two runs at once never escalate the same
 * complaint twice) and each escalation is POSTed to the configured webhook.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:escalation-claim;DB_CLOSE_DELAY=-1;MODE=PostgreSQL")
@ActiveProfiles("test")
class EscalationClaimAndNotifyIntegrationTest {

    private static final BlockingQueue<String> webhookBodies = new LinkedBlockingQueue<>();
    private static HttpServer webhook;

    @DynamicPropertySource
    static void webhookUrl(DynamicPropertyRegistry registry) throws IOException {
        webhook = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        webhook.createContext("/hook", exchange -> {
            webhookBodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });
        webhook.start();
        registry.add("urbanpulse.notify.webhook-url",
                () -> "http://127.0.0.1:" + webhook.getAddress().getPort() + "/hook");
    }

    @AfterAll
    static void stop() {
        if (webhook != null) {
            webhook.stop(0);
        }
    }

    @Autowired
    private EscalationService escalation;

    @Autowired
    private ComplaintRepository repository;

    @BeforeEach
    void seed() {
        repository.deleteAll();
        webhookBodies.clear();
        for (int i = 0; i < 6; i++) {
            Complaint c = new Complaint();
            c.setDescription("Overdue " + i);
            c.setCategory(Category.GARBAGE);
            c.setDepartment("Sanitation Department");
            c.setStatus(Status.RECEIVED);
            c.setLatitude(30.35);
            c.setLongitude(76.36);
            c.setCreatedAt(Instant.now().minus(Duration.ofDays(5)));
            c.setSlaDeadline(Instant.now().minus(Duration.ofDays(1)));
            repository.save(c);
        }
    }

    @Test
    void concurrentRunsEscalateEachComplaintExactlyOnce() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<CompletableFuture<Integer>> runs = java.util.stream.IntStream.range(0, 4)
                .mapToObj(i -> CompletableFuture.supplyAsync(() -> {
                    try {
                        start.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return escalation.escalateOverdue().size();
                })).toList();
        start.countDown();

        int total = 0;
        for (CompletableFuture<Integer> run : runs) {
            total += run.get(10, TimeUnit.SECONDS);
        }

        assertThat(total).isEqualTo(6);
        assertThat(repository.findAll()).allMatch(c -> c.getEscalatedAt() != null);
        assertThat(escalation.escalateOverdue()).isEmpty();
    }

    @Test
    void everyEscalationIsSentToTheWebhook() throws Exception {
        escalation.escalateOverdue();

        for (int i = 0; i < 6; i++) {
            String body = webhookBodies.poll(5, TimeUnit.SECONDS);
            assertThat(body).as("webhook call %d", i).isNotNull()
                    .contains("\"event\":\"ESCALATED\"")
                    .contains("Supervisor, Sanitation Department");
        }
        assertThat(webhookBodies.poll(300, TimeUnit.MILLISECONDS)).isNull();
    }
}
