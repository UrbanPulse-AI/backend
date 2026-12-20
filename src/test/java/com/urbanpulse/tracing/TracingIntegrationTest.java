package com.urbanpulse.tracing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.urbanpulse.model.Category;
import com.urbanpulse.model.Complaint;
import com.urbanpulse.service.EscalationNotifier;
import com.urbanpulse.service.EscalationScheduler;
import com.urbanpulse.service.EscalationService;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;

import java.net.InetSocketAddress;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The correlation id end to end, with login on (so 401s go through Spring Security). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:tracing-test;DB_CLOSE_DELAY=-1;MODE=PostgreSQL")
@ActiveProfiles({"test", "secure"})
class TracingIntegrationTest {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private ObjectMapper mapper;

    private ResponseEntity<String> get(String url, String correlationId, String origin) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBasicAuth("pwd.official", "pwd-demo");
        if (correlationId != null) {
            headers.set(CorrelationId.HEADER, correlationId);
        }
        if (origin != null) {
            headers.set(HttpHeaders.ORIGIN, origin);
        }
        return rest.exchange(url, HttpMethod.GET, new HttpEntity<>(headers), String.class);
    }

    @Test
    void generatesAnIdWhenTheClientSendsNone() {
        ResponseEntity<String> response = get("/api/complaints", null, null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(UUID.fromString(response.getHeaders().getFirst(CorrelationId.HEADER))).isNotNull();
    }

    @Test
    void echoesAValidClientId() {
        ResponseEntity<String> response = get("/api/complaints", "trace-abc-123", null);

        assertThat(response.getHeaders().getFirst(CorrelationId.HEADER)).isEqualTo("trace-abc-123");
    }

    @Test
    void replacesAnUnsafeClientId() {
        ResponseEntity<String> response = get("/api/complaints", "<script>alert(1)</script>", null);

        String id = response.getHeaders().getFirst(CorrelationId.HEADER);
        assertThat(id).isNotEqualTo("<script>alert(1)</script>");
        assertThat(UUID.fromString(id)).isNotNull();
    }

    @Test
    void errorBodiesCarryTheSameId() throws Exception {
        ResponseEntity<String> response = get("/api/complaints/999999", "trace-404", null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        JsonNode body = mapper.readTree(response.getBody());
        assertThat(body.get("correlationId").asText()).isEqualTo("trace-404");
    }

    @Test
    void unauthenticatedRequestsGetAnIdToo_theFilterRunsBeforeSecurity() throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.set(CorrelationId.HEADER, "trace-401");
        ResponseEntity<String> response = rest.exchange("/api/complaints", HttpMethod.GET,
                new HttpEntity<>(headers), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getHeaders().getFirst(CorrelationId.HEADER)).isEqualTo("trace-401");
        assertThat(mapper.readTree(response.getBody()).get("correlationId").asText()).isEqualTo("trace-401");
    }

    @Test
    void browsersMayReadTheHeader() {
        ResponseEntity<String> response = get("/api/complaints", "trace-cors", "http://localhost:5173");

        assertThat(response.getHeaders().getAccessControlExposeHeaders()).contains(CorrelationId.HEADER);
    }

    @Test
    void eachSchedulerRunHasItsOwnId() {
        EscalationService service = mock(EscalationService.class);
        AtomicReference<String> seen = new AtomicReference<>();
        when(service.escalateOverdue()).thenAnswer(inv -> {
            seen.set(MDC.get(CorrelationId.MDC_KEY));
            return List.of();
        });

        new EscalationScheduler(service).run();

        assertThat(seen.get()).startsWith("sla-");
        assertThat(MDC.get(CorrelationId.MDC_KEY)).isNull();
    }

    @Test
    void webhookCarriesTheCurrentId() throws Exception {
        AtomicReference<String> received = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/hook", exchange -> {
            received.set(exchange.getRequestHeaders().getFirst(CorrelationId.HEADER));
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });
        server.start();
        try {
            EscalationNotifier notifier = new EscalationNotifier(
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/hook", RestClient.builder());
            Complaint c = new Complaint();
            c.setCategory(Category.POTHOLE);
            c.setDepartment("Public Works Department");

            MDC.put(CorrelationId.MDC_KEY, "sla-run-1");
            try {
                notifier.escalated(c, "it missed its SLA");
            } finally {
                MDC.clear();
            }
        } finally {
            server.stop(0);
        }
        assertThat(received.get()).isEqualTo("sla-run-1");
    }
}
