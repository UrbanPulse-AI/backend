package com.urbanpulse.api;

import com.urbanpulse.model.Category;
import com.urbanpulse.model.Complaint;
import com.urbanpulse.model.Status;
import com.urbanpulse.repository.ComplaintRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Proves the real @Scheduled job fires by itself: no endpoint call, just an
 * overdue complaint and a short interval. Uses its own context (distinct
 * properties) so it cannot disturb the other tests.
 */
@SpringBootTest(properties = {
        "urbanpulse.sla.escalation.enabled=true",
        "urbanpulse.sla.escalation.interval-ms=300",
        "spring.datasource.url=jdbc:h2:mem:scheduler-test;DB_CLOSE_DELAY=-1;MODE=PostgreSQL"
})
@ActiveProfiles("test")
class EscalationSchedulerIntegrationTest {

    @Autowired
    private ComplaintRepository repository;

    @Test
    void schedulerEscalatesAnOverdueComplaintWithoutAnyRequest() {
        Complaint c = new Complaint();
        c.setDescription("Overdue and waiting for the scheduler");
        c.setCategory(Category.GARBAGE);
        c.setDepartment("Sanitation Department");
        c.setStatus(Status.RECEIVED);
        c.setLatitude(30.35);
        c.setLongitude(76.36);
        c.setCreatedAt(Instant.now().minus(Duration.ofDays(5)));
        c.setSlaDeadline(Instant.now().minus(Duration.ofDays(3)));
        Complaint saved = repository.save(c);

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(repository.findById(saved.getId()).orElseThrow().getEscalatedAt()).isNotNull());

        assertThat(repository.findById(saved.getId()).orElseThrow().getEscalatedTo())
                .isEqualTo("Supervisor, Sanitation Department");
    }
}
