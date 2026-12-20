package com.urbanpulse.events;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanpulse.model.Complaint;
import com.urbanpulse.repository.ComplaintRepository;
import com.urbanpulse.service.EscalationService;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

/** Complaint changes end up on a real Kafka topic (Docker). Skipped without Docker. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.datasource.url=jdbc:h2:mem:kafka-test;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
                "urbanpulse.events.kafka.enabled=true",
                // The test runs the relay itself, so it decides when events are sent.
                "urbanpulse.events.kafka.relay-interval=PT1H"})
@ActiveProfiles("test")
class KafkaEventStreamingIntegrationTest {

    @Container
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.8.0");

    @DynamicPropertySource
    static void kafka(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    @Autowired
    private TestRestTemplate rest;
    @Autowired
    private OutboxRelay relay;
    @Autowired
    private OutboxEventRepository outbox;
    @Autowired
    private ComplaintRepository complaints;
    @Autowired
    private EscalationService escalation;
    @Autowired
    private EventStreamingProperties props;
    @Autowired
    private ObjectMapper mapper;

    @Test
    void createStatusChangeAndEscalationAreStreamedOnceAndInOrder() throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Correlation-ID", "kafka-test-1");
        ResponseEntity<String> created = rest.exchange("/api/complaints", HttpMethod.POST, new HttpEntity<>(
                Map.of("description", "Pothole near the school gate, call 9876543210", "category", "POTHOLE",
                        "latitude", 30.35, "longitude", 76.36), headers), String.class);
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        long id = mapper.readTree(created.getBody()).get("id").asLong();

        assertThat(rest.exchange("/api/complaints/" + id + "/status", HttpMethod.PATCH,
                new HttpEntity<>(Map.of("status", "ASSIGNED")), String.class).getStatusCode()).isEqualTo(HttpStatus.OK);

        Complaint c = complaints.findById(id).orElseThrow();
        c.setSlaDeadline(Instant.now().minus(Duration.ofHours(1)));
        complaints.save(c);
        assertThat(escalation.escalateOverdue()).hasSize(1);

        assertThat(outbox.countByPublishedAtIsNull()).isEqualTo(3);
        assertThat(relay.publishPending()).isEqualTo(3);
        assertThat(outbox.countByPublishedAtIsNull()).isZero();
        assertThat(relay.publishPending()).isZero(); // nothing is sent twice

        List<ConsumerRecord<String, String>> records = consumeAll();
        assertThat(records).hasSize(3);
        assertThat(records).extracting(ConsumerRecord::key).containsOnly(String.valueOf(id));
        List<String> types = new ArrayList<>();
        for (ConsumerRecord<String, String> r : records) {
            JsonNode payload = mapper.readTree(r.value());
            types.add(payload.get("type").asText());
            assertThat(payload.get("complaintId").asLong()).isEqualTo(id);
            assertThat(header(r, "eventId")).isEqualTo(payload.get("eventId").asText());
            // No personal data on the stream.
            assertThat(r.value()).doesNotContain("9876543210").doesNotContain("school").doesNotContain("UP-");
            assertThat(payload.has("description")).isFalse();
        }
        assertThat(types).containsExactly("CREATED", "STATUS_CHANGED", "ESCALATED");
        assertThat(header(records.get(0), "X-Correlation-ID")).isEqualTo("kafka-test-1");
        assertThat(mapper.readTree(records.get(2).value()).get("escalationLevel").asInt()).isEqualTo(1);
    }

    private static String header(ConsumerRecord<String, String> r, String name) {
        return new String(r.headers().lastHeader(name).value(), StandardCharsets.UTF_8);
    }

    private List<ConsumerRecord<String, String>> consumeAll() {
        Properties p = new Properties();
        p.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        p.put(ConsumerConfig.GROUP_ID_CONFIG, "test-" + System.nanoTime());
        p.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        p.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        p.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        List<ConsumerRecord<String, String>> out = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(p)) {
            consumer.subscribe(List.of(props.getTopic()));
            long deadline = System.currentTimeMillis() + 15_000;
            while (out.size() < 3 && System.currentTimeMillis() < deadline) {
                consumer.poll(Duration.ofMillis(500)).forEach(out::add);
            }
            // A little longer, to catch any duplicate.
            consumer.poll(Duration.ofSeconds(1)).forEach(out::add);
        }
        return out;
    }
}
