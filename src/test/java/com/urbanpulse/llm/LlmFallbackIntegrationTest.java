package com.urbanpulse.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.cache.CacheManager;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The whole flow through the real endpoints, with a fake Gemini server. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:llm-test;DB_CLOSE_DELAY=-1;MODE=PostgreSQL")
@ActiveProfiles("test")
class LlmFallbackIntegrationTest {

    private static final FakeGemini GEMINI;

    static {
        try {
            GEMINI = new FakeGemini();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @DynamicPropertySource
    static void gemini(DynamicPropertyRegistry registry) {
        registry.add("urbanpulse.llm.gemini.api-key", () -> "test-key");
        registry.add("urbanpulse.llm.gemini.base-url", GEMINI::baseUrl);
    }

    @AfterAll
    static void stop() {
        GEMINI.close();
    }

    @Autowired
    private TestRestTemplate rest;
    @Autowired
    private ObjectMapper mapper;
    @Autowired
    private CacheManager caches;

    @BeforeEach
    void reset() {
        GEMINI.reset();
        caches.getCache("llmCategory").clear();
    }

    private JsonNode classify(String description) throws Exception {
        ResponseEntity<String> r = rest.postForEntity("/api/classify", Map.of("description", description), String.class);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);
        return mapper.readTree(r.getBody());
    }

    @Test
    void confidentTextIsDecidedByNaiveBayesWithoutAnLlmCall() throws Exception {
        JsonNode r = classify("Streetlight is not working and the lane is dark at night");

        assertThat(r.get("decidedBy").asText()).isEqualTo("NAIVE_BAYES");
        assertThat(r.get("category").asText()).isEqualTo("STREETLIGHT");
        assertThat(GEMINI.received()).isEmpty();
    }

    @Test
    void vagueTextIsDecidedByTheLlm() throws Exception {
        GEMINI.thenAnswer("{\"category\":\"DRAINAGE\"}");

        JsonNode r = classify("Something is wrong near my house");

        assertThat(r.get("decidedBy").asText()).isEqualTo("LLM");
        assertThat(r.get("category").asText()).isEqualTo("DRAINAGE");
        assertThat(r.get("confident").asBoolean()).isTrue();
        assertThat(r.get("department").asText()).isEqualTo("Public Works Department");
        // Existing fields are still there (Naive Bayes numbers).
        assertThat(r.get("confidence").isNumber()).isTrue();
        assertThat(r.get("scores").size()).isEqualTo(6);
    }

    @Test
    void aComplaintWithoutCategoryIsFiledWithTheLlmsAnswer() throws Exception {
        GEMINI.thenAnswer("{\"category\":\"GARBAGE\"}");

        ResponseEntity<String> r = rest.postForEntity("/api/public/complaints",
                Map.of("description", "Something is wrong near the temple", "latitude", 30.35, "longitude", 76.36),
                String.class);

        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        JsonNode body = mapper.readTree(r.getBody());
        assertThat(body.get("category").asText()).isEqualTo("GARBAGE");
        assertThat(body.get("department").asText()).isEqualTo("Sanitation Department");
    }

    @Test
    void anInvalidLlmAnswerKeepsTheOld400() throws Exception {
        GEMINI.thenAnswer("{\"category\":\"NOT_A_CATEGORY\"}");

        ResponseEntity<String> r = rest.postForEntity("/api/complaints",
                Map.of("description", "Something is wrong near my office", "latitude", 30.35, "longitude", 76.36),
                String.class);

        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(mapper.readTree(r.getBody()).get("message").asText()).contains("category is required");
    }

    @Test
    void theSameTextIsAskedOnlyOnce() throws Exception {
        GEMINI.thenAnswer("{\"category\":\"POTHOLE\"}");

        classify("Something is wrong on my street");
        JsonNode second = classify("something is wrong   on my STREET");

        assertThat(second.get("decidedBy").asText()).isEqualTo("LLM");
        assertThat(second.get("category").asText()).isEqualTo("POTHOLE");
        assertThat(GEMINI.received()).hasSize(1);
    }
}
