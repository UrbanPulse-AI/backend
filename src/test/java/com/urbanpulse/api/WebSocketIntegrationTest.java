package com.urbanpulse.api;

import com.urbanpulse.model.Complaint;
import com.urbanpulse.model.Status;
import com.urbanpulse.repository.ComplaintRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.broker.SimpleBrokerMessageHandler;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

import java.lang.reflect.Type;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** Opens a real STOMP-over-WebSocket connection and checks live events are pushed. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class WebSocketIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private ComplaintRepository repository;

    private final BlockingQueue<Map<String, Object>> received = new LinkedBlockingQueue<>();
    @Autowired
    private SimpleBrokerMessageHandler broker;

    private StompSession session;

    @BeforeEach
    void connectAndSubscribe() throws Exception {
        repository.deleteAll();

        WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
        client.setMessageConverter(new MappingJackson2MessageConverter());
        session = client.connectAsync("ws://localhost:" + port + "/ws", new StompSessionHandlerAdapter() {
        }).get(5, TimeUnit.SECONDS);

        session.subscribe(WebSocketConfig.COMPLAINTS_TOPIC, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) {
                return Map.class;
            }

            @Override
            @SuppressWarnings("unchecked")
            public void handleFrame(StompHeaders headers, Object payload) {
                received.add((Map<String, Object>) payload);
            }
        });
        awaitSubscriptionRegistered();
    }

    /**
     * SUBSCRIBE is asynchronous and Spring's simple broker sends no receipt, so
     * poll the broker's registry until our subscription is live. Otherwise an
     * event published right after subscribe() could be missed (flaky test).
     */
    private void awaitSubscriptionRegistered() throws InterruptedException {
        SimpMessageHeaderAccessor probe = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
        probe.setDestination(WebSocketConfig.COMPLAINTS_TOPIC);
        Message<byte[]> probeMessage = MessageBuilder.createMessage(new byte[0], probe.getMessageHeaders());

        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (broker.getSubscriptionRegistry().findSubscriptions(probeMessage).isEmpty()) {
            assertThat(System.nanoTime()).as("subscription registered within 5s").isLessThan(deadline);
            Thread.sleep(20);
        }
    }

    @AfterEach
    void disconnect() {
        if (session != null && session.isConnected()) {
            session.disconnect();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void creatingAComplaintPushesACreatedEvent() throws Exception {
        Map<String, Object> body = Map.of("description", "Big pothole on the main road",
                "category", "POTHOLE", "latitude", 30.35, "longitude", 76.36);
        Complaint created = rest.postForEntity("/api/complaints", body, Complaint.class).getBody();

        Map<String, Object> event = received.poll(5, TimeUnit.SECONDS);

        assertThat(event).as("event received within 5s").isNotNull();
        assertThat(event.get("type")).isEqualTo("CREATED");
        Map<String, Object> pushed = (Map<String, Object>) event.get("complaint");
        assertThat(((Number) pushed.get("id")).longValue()).isEqualTo(created.getId());
        assertThat(pushed.get("category")).isEqualTo("POTHOLE");
        assertThat(pushed.get("status")).isEqualTo("RECEIVED");
    }

    @Test
    @SuppressWarnings("unchecked")
    void changingStatusPushesAStatusChangedEvent() throws Exception {
        Map<String, Object> body = Map.of("description", "Garbage not collected",
                "category", "GARBAGE", "latitude", 30.35, "longitude", 76.36);
        Complaint created = rest.postForEntity("/api/complaints", body, Complaint.class).getBody();
        assertThat(received.poll(5, TimeUnit.SECONDS)).isNotNull(); // drain the CREATED event

        rest.exchange("/api/complaints/" + created.getId() + "/status", HttpMethod.PATCH,
                new HttpEntity<>(Map.of("status", Status.ASSIGNED.name())), String.class);
        Map<String, Object> event = received.poll(5, TimeUnit.SECONDS);

        assertThat(event).as("event received within 5s").isNotNull();
        assertThat(event.get("type")).isEqualTo("STATUS_CHANGED");
        assertThat(((Map<String, Object>) event.get("complaint")).get("status")).isEqualTo("ASSIGNED");
    }

    @Test
    @SuppressWarnings("unchecked")
    void escalatingAnOverdueComplaintPushesAnEscalatedEvent() throws Exception {
        Map<String, Object> body = Map.of("description", "Overdue streetlight",
                "category", "STREETLIGHT", "latitude", 30.35, "longitude", 76.36);
        Complaint created = rest.postForEntity("/api/complaints", body, Complaint.class).getBody();
        assertThat(received.poll(5, TimeUnit.SECONDS)).isNotNull(); // drain the CREATED event

        Complaint overdue = repository.findById(created.getId()).orElseThrow();
        overdue.setSlaDeadline(Instant.now().minus(Duration.ofDays(1)));
        repository.save(overdue);
        rest.postForObject("/api/complaints/escalate-overdue", null, Map.class);
        Map<String, Object> event = received.poll(5, TimeUnit.SECONDS);

        assertThat(event).as("event received within 5s").isNotNull();
        assertThat(event.get("type")).isEqualTo("ESCALATED");
        Map<String, Object> pushed = (Map<String, Object>) event.get("complaint");
        assertThat(((Number) pushed.get("id")).longValue()).isEqualTo(created.getId());
        assertThat(pushed.get("escalatedTo")).isEqualTo("Supervisor, Electrical / Street Lighting");
    }

    @Test
    void rejectedRequestPushesNoEvent() throws Exception {
        rest.postForEntity("/api/complaints", Map.of("description", " ", "latitude", 1, "longitude", 1), String.class);

        assertThat(received.poll(1, TimeUnit.SECONDS)).isNull();
    }
}
