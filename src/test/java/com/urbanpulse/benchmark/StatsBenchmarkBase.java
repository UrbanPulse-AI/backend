package com.urbanpulse.benchmark;

import com.urbanpulse.model.Category;
import com.urbanpulse.model.Complaint;
import com.urbanpulse.model.Status;
import com.urbanpulse.repository.ComplaintRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * GET /api/complaints/stats over HTTP on a seeded table of 10,000 complaints.
 * Subclasses pick the database (H2 or PostgreSQL) and the cache (none, Caffeine or Redis).
 *
 * Two phases: one client sending requests one after another, then CLIENTS
 * concurrent clients (a simple load test) reporting throughput and latency.
 */
abstract class StatsBenchmarkBase {

    static final int COMPLAINTS = 10_000;
    static final int WARMUP = 50;
    static final int MEASURED = 500;
    static final int CLIENTS = 16;
    static final int PER_CLIENT = 200;

    @org.springframework.boot.test.web.server.LocalServerPort
    int port;

    @Autowired
    TestRestTemplate rest;
    @Autowired
    ComplaintRepository repository;

    abstract String label();

    @Test
    void measure() throws Exception {
        seed();
        for (int i = 0; i < WARMUP; i++) {
            get();
        }
        long[] nanos = new long[MEASURED];
        for (int i = 0; i < MEASURED; i++) {
            long t = System.nanoTime();
            get();
            nanos[i] = System.nanoTime() - t;
        }
        String md = String.format(java.util.Locale.ROOT,
                "| %s | %d | 1 client, %d requests | %s | %s | |\n", label(), COMPLAINTS, MEASURED,
                Percentiles.fmt(Percentiles.ms(nanos, 50)), Percentiles.fmt(Percentiles.ms(nanos, 95)))
                + concurrent()
                + "\nMachine: " + Percentiles.machine() + "\n";
        Percentiles.write("stats-" + label().replaceAll("[^A-Za-z0-9]+", "-").toLowerCase() + ".md", md);
    }

    /** CLIENTS threads, each sending PER_CLIENT requests back to back over its own keep-alive connection. */
    private String concurrent() throws Exception {
        java.net.http.HttpClient client = java.net.http.HttpClient.newBuilder()
                .executor(java.util.concurrent.Executors.newFixedThreadPool(CLIENTS)).build();
        java.net.http.HttpRequest request = java.net.http.HttpRequest.newBuilder(
                java.net.URI.create("http://localhost:" + port + "/api/complaints/stats")).GET().build();
        long[] nanos = new long[CLIENTS * PER_CLIENT];
        java.util.concurrent.atomic.AtomicInteger errors = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(CLIENTS);
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        List<java.util.concurrent.Future<?>> done = new ArrayList<>();
        for (int t = 0; t < CLIENTS; t++) {
            int offset = t * PER_CLIENT;
            done.add(pool.submit(() -> {
                start.await();
                for (int i = 0; i < PER_CLIENT; i++) {
                    long t0 = System.nanoTime();
                    java.net.http.HttpResponse<String> r = client.send(request,
                            java.net.http.HttpResponse.BodyHandlers.ofString());
                    nanos[offset + i] = System.nanoTime() - t0;
                    if (r.statusCode() != 200) {
                        errors.incrementAndGet();
                    }
                }
                return null;
            }));
        }
        long wall = System.nanoTime();
        start.countDown();
        for (java.util.concurrent.Future<?> f : done) {
            f.get();
        }
        wall = System.nanoTime() - wall;
        pool.shutdown();
        double perSecond = nanos.length / (wall / 1e9);
        return String.format(java.util.Locale.ROOT,
                "| %s | %d | %d clients x %d requests (%d errors) | %s | %s | %.0f req/s |\n", label(), COMPLAINTS,
                CLIENTS, PER_CLIENT, errors.get(), Percentiles.fmt(Percentiles.ms(nanos, 50)),
                Percentiles.fmt(Percentiles.ms(nanos, 95)), perSecond);
    }

    private void get() {
        ResponseEntity<String> r = rest.getForEntity("/api/complaints/stats", String.class);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    private void seed() {
        repository.deleteAllInBatch();
        Random random = new Random(42);
        Category[] categories = Category.values();
        Status[] statuses = Status.values();
        Instant now = Instant.now();
        List<Complaint> batch = new ArrayList<>();
        for (int i = 0; i < COMPLAINTS; i++) {
            Complaint c = new Complaint();
            Category category = categories[random.nextInt(categories.length)];
            c.setDescription("Seeded complaint " + i);
            c.setCategory(category);
            c.setDepartment("Department " + category.ordinal());
            c.setStatus(statuses[random.nextInt(statuses.length)]);
            c.setLatitude(30.30 + random.nextDouble() * 0.1);
            c.setLongitude(76.30 + random.nextDouble() * 0.1);
            c.setCreatedAt(now.minus(Duration.ofHours(random.nextInt(24 * 30))));
            c.setSlaDeadline(now.plus(Duration.ofHours(random.nextInt(96) - 48)));
            batch.add(c);
            if (batch.size() == 1_000) {
                repository.saveAll(batch);
                batch.clear();
            }
        }
        repository.saveAll(batch);
        assertThat(repository.count()).isEqualTo(COMPLAINTS);
    }
}
