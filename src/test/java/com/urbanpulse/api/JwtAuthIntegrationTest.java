package com.urbanpulse.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanpulse.model.Category;
import com.urbanpulse.model.Complaint;
import com.urbanpulse.model.Status;
import com.urbanpulse.repository.ComplaintRepository;
import org.junit.jupiter.api.BeforeEach;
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

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Token login (POST /api/auth/login), bearer-token access and complaint ownership. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:jwt-test;DB_CLOSE_DELAY=-1;MODE=PostgreSQL")
@ActiveProfiles({"test", "secure"})
class JwtAuthIntegrationTest {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private ComplaintRepository repository;

    @Autowired
    private ObjectMapper mapper;

    private Complaint sanitationComplaint;

    @BeforeEach
    void seed() {
        repository.deleteAll();
        Complaint c = new Complaint();
        c.setDescription("Garbage near park");
        c.setCategory(Category.GARBAGE);
        c.setDepartment("Sanitation Department");
        c.setStatus(Status.RECEIVED);
        c.setLatitude(30.35);
        c.setLongitude(76.36);
        c.setCreatedAt(Instant.now());
        c.setSlaDeadline(Instant.now().plusSeconds(3600));
        sanitationComplaint = repository.save(c);
    }

    private ResponseEntity<String> login(String user, String password) {
        return rest.postForEntity("/api/auth/login", Map.of("username", user, "password", password), String.class);
    }

    private String token(String user, String password) throws Exception {
        ResponseEntity<String> response = login(user, password);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return mapper.readTree(response.getBody()).get("token").asText();
    }

    private ResponseEntity<String> call(String token, HttpMethod method, String url, Object body) {
        HttpHeaders headers = new HttpHeaders();
        if (token != null) {
            headers.setBearerAuth(token);
        }
        return rest.exchange(url, method, new HttpEntity<>(body, headers), String.class);
    }

    @Test
    void configIsPublicAndSaysLoginIsOn() throws Exception {
        ResponseEntity<String> response = rest.getForEntity("/api/auth/config", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(mapper.readTree(response.getBody()).get("securityEnabled").asBoolean()).isTrue();
    }

    @Test
    void loginReturnsABearerTokenWithRoleAndDepartment() throws Exception {
        JsonNode body = mapper.readTree(login("pwd.official", "pwd-demo").getBody());

        assertThat(body.get("tokenType").asText()).isEqualTo("Bearer");
        assertThat(body.get("token").asText().split("\\.")).hasSize(3);
        assertThat(body.get("role").asText()).isEqualTo("OFFICIAL");
        assertThat(body.get("department").asText()).isEqualTo("Public Works Department");
        assertThat(Instant.parse(body.get("expiresAt").asText())).isAfter(Instant.now());
    }

    @Test
    void wrongPasswordIsRejectedWithoutAToken() {
        ResponseEntity<String> response = login("citizen", "nope");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getBody()).doesNotContain("token\"");
    }

    @Test
    void blankCredentialsAreA400() {
        assertThat(rest.postForEntity("/api/auth/login", Map.of("username", "", "password", ""), String.class)
                .getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void bearerTokenAuthenticatesAndMeDescribesTheUser() throws Exception {
        String token = token("auditor", "auditor-demo");

        ResponseEntity<String> me = call(token, HttpMethod.GET, "/api/auth/me", null);
        assertThat(me.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(mapper.readTree(me.getBody()).get("role").asText()).isEqualTo("AUDITOR");
        assertThat(call(token, HttpMethod.GET, "/api/complaints/stats", null).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void tamperedOrMissingTokenGets401() throws Exception {
        String token = token("citizen", "citizen-demo");
        String tampered = token.substring(0, token.length() - 4) + (token.endsWith("AAAA") ? "BBBB" : "AAAA");

        assertThat(call(tampered, HttpMethod.GET, "/api/complaints", null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(call("not-a-jwt", HttpMethod.GET, "/api/complaints", null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(call(null, HttpMethod.GET, "/api/complaints", null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void tokenRolesAreEnforcedLikeBasicAuth() throws Exception {
        String citizen = token("citizen", "citizen-demo");
        String pwd = token("pwd.official", "pwd-demo");
        String sanitation = token("sanitation.official", "sanitation-demo");
        String id = String.valueOf(sanitationComplaint.getId());

        assertThat(call(citizen, HttpMethod.GET, "/api/complaints/stats", null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(call(pwd, HttpMethod.GET, "/api/complaints/" + id, null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(call(sanitation, HttpMethod.PATCH, "/api/complaints/" + id + "/status", Map.of("status", "ASSIGNED"))
                .getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void citizensSeeTheirOwnComplaintsUnderMineAndOwnerIsNeverExposed() throws Exception {
        String citizen = token("citizen", "citizen-demo");
        ResponseEntity<String> filed = call(citizen, HttpMethod.POST, "/api/complaints",
                Map.of("description", "Streetlight is out", "category", "STREETLIGHT", "latitude", 30.35, "longitude", 76.36));
        assertThat(filed.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(filed.getBody()).doesNotContain("filedBy");
        long id = mapper.readTree(filed.getBody()).get("id").asLong();

        assertThat(repository.findById(id).orElseThrow().getFiledBy()).isEqualTo("citizen");
        assertThat(ids(call(citizen, HttpMethod.GET, "/api/complaints/mine", null))).containsExactly(id);
        String auditor = token("auditor", "auditor-demo");
        assertThat(ids(call(auditor, HttpMethod.GET, "/api/complaints/mine", null))).isEmpty();
        assertThat(call(auditor, HttpMethod.GET, "/api/complaints", null).getBody()).doesNotContain("filedBy");
    }

    private List<Long> ids(ResponseEntity<String> response) throws Exception {
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        List<Long> out = new ArrayList<>();
        for (JsonNode n : mapper.readTree(response.getBody())) {
            out.add(n.get("id").asLong());
        }
        return out;
    }
}
