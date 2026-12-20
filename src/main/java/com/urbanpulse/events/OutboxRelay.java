package com.urbanpulse.events;

import com.urbanpulse.tracing.CorrelationId;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

/**
 * Sends outbox rows to Kafka, oldest first, then marks them sent.
 *
 * Delivery is at-least-once: if the app dies after Kafka acknowledged an event but
 * before it was marked sent, the row is sent again once its claim expires. Every
 * event carries a unique {@code eventId} header so consumers can drop duplicates.
 * The message key is the complaint id, so all events of one complaint land on the
 * same partition, in order.
 *
 * If Kafka is down nothing is lost: the rows wait in the database and the relay
 * stops at the first failure and tries again on its next run.
 */
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final OutboxEventRepository repository;
    private final KafkaTemplate<String, String> kafka;
    private final EventStreamingProperties props;

    public OutboxRelay(OutboxEventRepository repository, KafkaTemplate<String, String> kafka,
                       EventStreamingProperties props) {
        this.repository = repository;
        this.kafka = kafka;
        this.props = props;
    }

    @Scheduled(fixedDelayString = "${urbanpulse.events.kafka.relay-interval:PT1S}",
            initialDelayString = "${urbanpulse.events.kafka.relay-interval:PT1S}")
    public void run() {
        CorrelationId.runWithNew("outbox", () -> {
            publishPending();
            return null;
        });
    }

    /** Sends one batch. Returns how many events were sent. */
    public int publishPending() {
        Instant now = Instant.now();
        int sent = 0;
        for (OutboxEvent event : repository.findClaimable(now, PageRequest.of(0, props.getBatchSize()))) {
            if (repository.claim(event.getId(), now, now.plus(props.getClaimFor())) == 0) {
                continue; // another instance has it
            }
            try {
                ProducerRecord<String, String> record = new ProducerRecord<>(props.getTopic(),
                        String.valueOf(event.getComplaintId()), event.getPayload());
                record.headers().add("eventId", event.getEventId().getBytes(StandardCharsets.UTF_8));
                record.headers().add("eventType", event.getEventType().getBytes(StandardCharsets.UTF_8));
                if (event.getCorrelationId() != null) {
                    record.headers().add(CorrelationId.HEADER, event.getCorrelationId().getBytes(StandardCharsets.UTF_8));
                }
                kafka.send(record).get(props.getSendTimeout().toMillis(), TimeUnit.MILLISECONDS);
                repository.markPublished(event.getId(), Instant.now());
                sent++;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return sent;
            } catch (Exception e) {
                // Stop here so later events of the same complaint are not sent before this one.
                log.warn("Kafka unavailable: event {} ({}) stays in the outbox and will be retried ({})",
                        event.getId(), event.getEventType(), e.toString());
                return sent;
            }
        }
        repository.deletePublishedBefore(now.minus(props.getKeepPublishedFor()));
        if (sent > 0) {
            log.info("Sent {} complaint event(s) to Kafka topic {}", sent, props.getTopic());
        }
        return sent;
    }
}
