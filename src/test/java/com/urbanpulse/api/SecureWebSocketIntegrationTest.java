package com.urbanpulse.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanpulse.repository.ComplaintRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.messaging.Message;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.broker.SimpleBrokerMessageHandler;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

import java.lang.reflect.Type;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The live feed with login on: token on CONNECT, officials limited to their department topic. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:secure-ws-test;DB_CLOSE_DELAY=-1;MODE=PostgreSQL")
@ActiveProfiles({"test", "secure"})
class SecureWebSocketIntegrationTest {

    private static final String PWD_TOPIC = "/topic/departments/public-works-department";

    @LocalServerPort
    private int port;

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private ObjectMapper mapper;

    @Autowired
    private ComplaintRepository repository;

    @Autowired
    private SimpleBrokerMessageHandler broker;

    @BeforeEach
    void clean() {
        repository.deleteAll();
    }

    private String token(String user, String password) throws Exception {
        String body = rest.postForObject("/api/auth/login", Map.of("username", user, "password", password), String.class);
        return mapper.readTree(body).get("token").asText();
    }

    private StompSession connect(String token) throws Exception {
        WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
        client.setMessageConverter(new MappingJackson2MessageConverter());
        StompHeaders connectHeaders = new StompHeaders();
        if (token != null) {
            connectHeaders.add("Authorization", "Bearer " + token);
        }
        return client.connectAsync("ws://localhost:" + port + "/ws", new WebSocketHttpHeaders(), connectHeaders,
                new StompSessionHandlerAdapter() {
                }).get(5, TimeUnit.SECONDS);
    }

    private BlockingQueue<Map<String, Object>> subscribe(StompSession session, String topic) {
        BlockingQueue<Map<String, Object>> received = new LinkedBlockingQueue<>();
        session.subscribe(topic, new StompFrameHandler() {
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
        return received;
    }

    private void awaitSubscription(String topic) throws InterruptedException {
        SimpMessageHeaderAccessor probe = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
        probe.setDestination(topic);
        Message<byte[]> m = MessageBuilder.createMessage(new byte[0], probe.getMessageHeaders());
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (broker.getSubscriptionRegistry().findSubscriptions(m).isEmpty()) {
            assertThat(System.nanoTime()).as("subscription registered within 5s").isLessThan(deadline);
            Thread.sleep(20);
        }
    }

    private void file(String token, String category) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        rest.exchange("/api/complaints", HttpMethod.POST, new HttpEntity<>(Map.of("description", "Live test " + category,
                "category", category, "latitude", 30.35, "longitude", 76.36), headers), String.class);
    }

    @Test
    void connectWithoutATokenIsRefused() {
        assertThatThrownBy(() -> {
            StompSession s = connect(null);
            // Some clients report CONNECTED before the server's ERROR frame arrives.
            long deadline = System.currentTimeMillis() + 5000;
            while (s.isConnected() && System.currentTimeMillis() < deadline) {
                Thread.sleep(20);
            }
            if (!s.isConnected()) {
                throw new IllegalStateException("closed by server");
            }
        }).isNotNull();
    }

    @Test
    void officialReceivesOwnDepartmentEventsOnly() throws Exception {
        String citizen = token("citizen", "citizen-demo");
        StompSession session = connect(token("pwd.official", "pwd-demo"));
        BlockingQueue<Map<String, Object>> received = subscribe(session, PWD_TOPIC);
        awaitSubscription(PWD_TOPIC);

        file(citizen, "GARBAGE");   // Sanitation: must not arrive
        file(citizen, "POTHOLE");   // Public Works: must arrive

        Map<String, Object> event = received.poll(5, TimeUnit.SECONDS);
        assertThat(event).isNotNull();
        @SuppressWarnings("unchecked")
        Map<String, Object> complaint = (Map<String, Object>) event.get("complaint");
        assertThat(complaint.get("department")).isEqualTo("Public Works Department");
        assertThat(received.poll(500, TimeUnit.MILLISECONDS)).isNull();
        session.disconnect();
    }

    @Test
    void officialCannotSubscribeToTheCityWideFeed() throws Exception {
        StompSession session = connect(token("pwd.official", "pwd-demo"));
        subscribe(session, WebSocketConfig.COMPLAINTS_TOPIC);

        long deadline = System.currentTimeMillis() + 5000;
        while (session.isConnected() && System.currentTimeMillis() < deadline) {
            Thread.sleep(20);
        }
        assertThat(session.isConnected()).as("server closed the session after a forbidden SUBSCRIBE").isFalse();
    }

    @Test
    void auditorCanFollowTheCityWideFeed() throws Exception {
        StompSession session = connect(token("auditor", "auditor-demo"));
        BlockingQueue<Map<String, Object>> received = subscribe(session, WebSocketConfig.COMPLAINTS_TOPIC);
        awaitSubscription(WebSocketConfig.COMPLAINTS_TOPIC);

        file(token("citizen", "citizen-demo"), "GARBAGE");

        assertThat(received.poll(5, TimeUnit.SECONDS)).isNotNull();
        session.disconnect();
    }
}
