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

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Login and roles, using the throwaway demo accounts from application-secure.properties:
 * citizen, pwd.official (Public Works), sanitation.official (Sanitation), auditor.
 * Uses its own database so the other tests' data cannot interfere.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:security-test;DB_CLOSE_DELAY=-1;MODE=PostgreSQL")
@ActiveProfiles({"test", "secure"})
class SecurityIntegrationTest {

    private static final String PWD = "Public Works Department";
    private static final String SANITATION = "Sanitation Department";

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private ComplaintRepository repository;

    @Autowired
    private ObjectMapper mapper;

    private Complaint pwdComplaint;
    private Complaint sanitationComplaint;

    @BeforeEach
    void seed() {
        repository.deleteAll();
        pwdComplaint = seed("Pothole near market", Category.POTHOLE, PWD);
        sanitationComplaint = seed("Garbage near park", Category.GARBAGE, SANITATION);
    }

    private Complaint seed(String description, Category category, String department) {
        Complaint c = new Complaint();
        c.setDescription(description);
        c.setCategory(category);
        c.setDepartment(department);
        c.setStatus(Status.RECEIVED);
        c.setLatitude(30.35);
        c.setLongitude(76.36);
        c.setCreatedAt(Instant.now().minus(Duration.ofDays(10)));
        c.setSlaDeadline(Instant.now().minus(Duration.ofDays(5))); // overdue
        return repository.save(c);
    }

    private ResponseEntity<String> call(String user, String password, HttpMethod method, String url, Object body) {
        HttpHeaders headers = new HttpHeaders();
        if (user != null) {
            headers.setBasicAuth(user, password);
        }
        return rest.exchange(url, method, new HttpEntity<>(body, headers), String.class);
    }

    private ResponseEntity<String> get(String user, String password, String url) {
        return call(user, password, HttpMethod.GET, url, null);
    }

    private ResponseEntity<String> patchStatus(String user, String password, Long id, Status status) {
        return call(user, password, HttpMethod.PATCH, "/api/complaints/" + id + "/status",
                Map.of("status", status.name()));
    }

    private List<String> descriptions(ResponseEntity<String> response) throws Exception {
        List<String> out = new ArrayList<>();
        for (JsonNode n : mapper.readTree(response.getBody())) {
            out.add(n.get("description").asText());
        }
        return out;
    }

    // ---- authentication ----

    @Test
    void requestsWithoutCredentialsGet401AsJson() {
        ResponseEntity<String> response = get(null, null, "/api/complaints");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getBody()).contains("Authentication required").contains("\"status\":401");
        assertThat(response.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE)).startsWith("Basic");
    }

    @Test
    void wrongPasswordGets401() {
        assertThat(get("citizen", "not-the-password", "/api/complaints").getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void unknownUserGets401() {
        assertThat(get("nobody", "whatever", "/api/complaints").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void theBundledUiPageStaysPublic() {
        assertThat(get(null, null, "/").getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    // ---- citizen ----

    @Test
    void citizenCanFileAndReadButNotChangeStatusOrOpenDashboards() {
        ResponseEntity<String> filed = call("citizen", "citizen-demo", HttpMethod.POST, "/api/complaints",
                Map.of("description", "Streetlight is out", "category", "STREETLIGHT",
                        "latitude", 30.35, "longitude", 76.36));
        assertThat(filed.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        assertThat(get("citizen", "citizen-demo", "/api/complaints/" + pwdComplaint.getId()).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(patchStatus("citizen", "citizen-demo", pwdComplaint.getId(), Status.ASSIGNED).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(get("citizen", "citizen-demo", "/api/complaints/stats").getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(get("citizen", "citizen-demo", "/api/complaints/overdue").getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(call("citizen", "citizen-demo", HttpMethod.POST, "/api/complaints/escalate-overdue", null)
                .getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void filingRecordsWhoFiledIt() throws Exception {
        ResponseEntity<String> filed = call("citizen", "citizen-demo", HttpMethod.POST, "/api/complaints",
                Map.of("description", "Garbage not collected", "category", "GARBAGE",
                        "latitude", 30.35, "longitude", 76.36));
        long id = mapper.readTree(filed.getBody()).get("id").asLong();

        JsonNode history = mapper.readTree(get("auditor", "auditor-demo", "/api/complaints/" + id + "/history").getBody());

        assertThat(history.get(0).get("changedBy").asText()).isEqualTo("citizen");
    }

    // ---- official: limited to their own department ----

    @Test
    void officialSeesOnlyTheirOwnDepartmentsComplaints() throws Exception {
        assertThat(descriptions(get("pwd.official", "pwd-demo", "/api/complaints")))
                .containsExactly("Pothole near market");
        assertThat(descriptions(get("sanitation.official", "sanitation-demo", "/api/complaints")))
                .containsExactly("Garbage near park");
    }

    @Test
    void officialCannotWidenTheirViewWithADepartmentFilter() throws Exception {
        ResponseEntity<String> response =
                get("pwd.official", "pwd-demo", "/api/complaints?department=" + SANITATION);

        assertThat(descriptions(response)).containsExactly("Pothole near market");
    }

    @Test
    void officialGetsForbiddenOnAnotherDepartmentsComplaint() {
        long other = sanitationComplaint.getId();

        assertThat(get("pwd.official", "pwd-demo", "/api/complaints/" + other).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(get("pwd.official", "pwd-demo", "/api/complaints/" + other + "/history").getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(get("pwd.official", "pwd-demo", "/api/complaints/" + other + "/guidance").getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(patchStatus("pwd.official", "pwd-demo", other, Status.ASSIGNED).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(repository.findById(other).orElseThrow().getStatus()).isEqualTo(Status.RECEIVED);
    }

    @Test
    void officialCanChangeStatusInTheirDepartmentAndTheChangeIsAttributed() throws Exception {
        ResponseEntity<String> response = patchStatus("pwd.official", "pwd-demo", pwdComplaint.getId(), Status.ASSIGNED);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);

        JsonNode history = mapper.readTree(
                get("pwd.official", "pwd-demo", "/api/complaints/" + pwdComplaint.getId() + "/history").getBody());
        assertThat(history.get(history.size() - 1).get("toStatus").asText()).isEqualTo("ASSIGNED");
        assertThat(history.get(history.size() - 1).get("changedBy").asText()).isEqualTo("pwd.official");
    }

    @Test
    void officialStatsOverdueAndClustersCoverOnlyTheirDepartment() throws Exception {
        JsonNode stats = mapper.readTree(get("pwd.official", "pwd-demo", "/api/complaints/stats").getBody());
        assertThat(stats.get("total").asInt()).isEqualTo(1);
        assertThat(stats.get("overdue").asInt()).isEqualTo(1);

        assertThat(descriptions(get("pwd.official", "pwd-demo", "/api/complaints/overdue")))
                .containsExactly("Pothole near market");
    }

    @Test
    void officialEscalationResponseListsOnlyTheirOwnComplaints() throws Exception {
        ResponseEntity<String> response =
                call("pwd.official", "pwd-demo", HttpMethod.POST, "/api/complaints/escalate-overdue", null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode body = mapper.readTree(response.getBody());
        assertThat(body.get("escalated").asInt()).isEqualTo(1);
        assertThat(body.get("complaintIds").get(0).asLong()).isEqualTo(pwdComplaint.getId());
        // The check itself is global, like the scheduler: the other department's complaint was escalated too.
        assertThat(repository.findById(sanitationComplaint.getId()).orElseThrow().getEscalatedAt()).isNotNull();
    }

    // ---- auditor: read everything, change nothing ----

    @Test
    void auditorReadsAcrossDepartmentsButCannotChangeAnything() throws Exception {
        assertThat(descriptions(get("auditor", "auditor-demo", "/api/complaints")))
                .containsExactlyInAnyOrder("Pothole near market", "Garbage near park");
        JsonNode stats = mapper.readTree(get("auditor", "auditor-demo", "/api/complaints/stats").getBody());
        assertThat(stats.get("total").asInt()).isEqualTo(2);

        assertThat(patchStatus("auditor", "auditor-demo", pwdComplaint.getId(), Status.ASSIGNED).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(call("auditor", "auditor-demo", HttpMethod.POST, "/api/complaints/escalate-overdue", null)
                .getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }
}
