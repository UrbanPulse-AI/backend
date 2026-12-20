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
 * Subclasses pick the cache: none, Caffeine (memory) or Redis.
 */
abstract class StatsBenchmarkBase {

    static final int COMPLAINTS = 10_000;
    static final int WARMUP = 50;
    static final int MEASURED = 500;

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
                "| %s | %d | %d | %s | %s |\n", label(), COMPLAINTS, MEASURED,
                Percentiles.fmt(Percentiles.ms(nanos, 50)), Percentiles.fmt(Percentiles.ms(nanos, 95)))
                + "\nMachine: " + Percentiles.machine() + "\n";
        Percentiles.write("stats-" + label().replaceAll("[^A-Za-z0-9]+", "-").toLowerCase() + ".md", md);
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
