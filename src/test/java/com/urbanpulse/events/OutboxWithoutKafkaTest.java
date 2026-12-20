package com.urbanpulse.events;

import com.urbanpulse.api.ComplaintRequest;
import com.urbanpulse.model.Category;
import com.urbanpulse.service.ComplaintService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** Streaming on, but no broker reachable: nothing fails and nothing is lost. */
@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:outbox-test;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
        "urbanpulse.events.kafka.enabled=true",
        "urbanpulse.events.kafka.relay-interval=PT1H",
        "urbanpulse.events.kafka.send-timeout=2s",
        "spring.kafka.bootstrap-servers=127.0.0.1:1",
        "spring.kafka.producer.properties.max.block.ms=1000"})
@ActiveProfiles("test")
class OutboxWithoutKafkaTest {

    @Autowired
    private ComplaintService service;
    @Autowired
    private OutboxEventRepository outbox;
    @Autowired
    private OutboxRelay relay;
    @Autowired
    private TransactionTemplate tx;

    @BeforeEach
    void empty() {
        outbox.deleteAll();
    }

    private static ComplaintRequest request() {
        ComplaintRequest r = new ComplaintRequest();
        r.setDescription("Streetlight off on the ring road");
        r.setCategory(Category.STREETLIGHT);
        r.setLatitude(30.35);
        r.setLongitude(76.36);
        return r;
    }

    @Test
    void kafkaDown_theRequestSucceedsAndTheEventWaitsInTheOutbox() {
        service.create(request());

        assertThat(outbox.countByPublishedAtIsNull()).isEqualTo(1);
        assertThat(relay.publishPending()).isZero();
        assertThat(outbox.countByPublishedAtIsNull()).isEqualTo(1);
        assertThat(outbox.findAll().get(0).getAttempts()).isEqualTo(1);
    }

    @Test
    void aRolledBackChangeLeavesNoEvent() {
        tx.executeWithoutResult(status -> {
            service.create(request());
            status.setRollbackOnly();
        });

        assertThat(outbox.count()).isZero();
    }

    @Test
    void onlyOneRelayCanClaimARow() {
        service.create(request());
        Long id = outbox.findAll().get(0).getId();
        Instant now = Instant.now();

        assertThat(outbox.claim(id, now, now.plusSeconds(30))).isEqualTo(1);
        assertThat(outbox.claim(id, now, now.plusSeconds(30))).isZero();
        // After the claim expires (the first relay crashed), another relay may take it.
        assertThat(outbox.claim(id, now.plusSeconds(31), now.plusSeconds(61))).isEqualTo(1);
    }
}
