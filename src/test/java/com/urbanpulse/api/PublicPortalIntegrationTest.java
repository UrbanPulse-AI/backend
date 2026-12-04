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
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.util.LinkedMultiValueMap;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The public portal with login ON: anonymous filing with a ticket id, tracking,
 * photos, feedback that reopens and escalates, the department directory, and the
 * rule that other citizens never see someone's ticket id.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:public-portal-test;DB_CLOSE_DELAY=-1;MODE=PostgreSQL")
@ActiveProfiles({"test", "secure"})
class PublicPortalIntegrationTest {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D};
    private static final String PWD = "Public Works Department";

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private ComplaintRepository repository;

    @Autowired
    private ObjectMapper mapper;

    @BeforeEach
    void clean() {
        repository.deleteAll();
    }

    private JsonNode json(ResponseEntity<String> r) throws Exception {
        return mapper.readTree(r.getBody());
    }

    private ResponseEntity<String> call(String user, HttpMethod method, String url, Object body) {
        HttpHeaders headers = new HttpHeaders();
        if (user != null) {
            headers.setBasicAuth(user, switch (user) {
                case "citizen" -> "citizen-demo";
                case "pwd.official" -> "pwd-demo";
                case "sanitation.official" -> "sanitation-demo";
                case "auditor" -> "auditor-demo";
                default -> throw new IllegalArgumentException(user);
            });
        }
        if (body instanceof LinkedMultiValueMap<?, ?>) {
            headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        }
        return rest.exchange(url, method, new HttpEntity<>(body, headers), String.class);
    }

    private JsonNode fileAnonymously() throws Exception {
        ResponseEntity<String> r = call(null, HttpMethod.POST, "/api/public/complaints",
                Map.of("description", "Huge pothole on the main road", "category", "POTHOLE",
                        "latitude", 30.35, "longitude", 76.36));
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return json(r);
    }

    private void moveTo(long id, String... statuses) {
        for (String s : statuses) {
            assertThat(call("pwd.official", HttpMethod.PATCH, "/api/complaints/" + id + "/status", Map.of("status", s))
                    .getStatusCode()).isEqualTo(HttpStatus.OK);
        }
    }

    private long idOf(String ticketId) {
        return repository.findByTicketId(ticketId).orElseThrow().getId();
    }

    private static LinkedMultiValueMap<String, Object> photo(byte[] bytes, String name) {
        LinkedMultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("file", new ByteArrayResource(bytes) {
            @Override
            public String getFilename() {
                return name;
            }
        });
        return form;
    }

    @Test
    void anonymousFilingReturnsATicketThatCanBeTrackedInAnyCase() throws Exception {
        JsonNode filed = fileAnonymously();
        String ticket = filed.get("ticketId").asText();
        assertThat(ticket).matches("UP-[23456789ABCDEFGHJKMNPQRSTVWXYZ]{8}");
        assertThat(filed.get("department").asText()).isEqualTo(PWD);
        assertThat(filed.get("responsible").asText()).isEqualTo(PWD);
        assertThat(filed.get("ladder")).hasSize(3);

        ResponseEntity<String> tracked = call(null, HttpMethod.GET,
                "/api/public/tickets/" + ticket.substring(3).toLowerCase(), null);
        assertThat(tracked.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode t = json(tracked);
        assertThat(t.get("status").asText()).isEqualTo("RECEIVED");
        assertThat(t.get("timeline").get(0).get("by").asText()).isEqualTo("Citizen");
        assertThat(t.get("feedbackOpen").asBoolean()).isFalse();

        JsonNode guidance = json(call(null, HttpMethod.GET, "/api/public/tickets/" + ticket + "/guidance", null));
        assertThat(guidance.get("script").asText()).contains(ticket);

        assertThat(call(null, HttpMethod.GET, "/api/public/tickets/UP-NOPE2345", null).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(call(null, HttpMethod.GET, "/api/public/tickets/garbage", null).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void feedbackOnlyAfterResolutionAndOncePerResolution() throws Exception {
        String ticket = fileAnonymously().get("ticketId").asText();
        String url = "/api/public/tickets/" + ticket + "/feedback";
        Map<String, Object> happy = Map.of("rating", 5, "resolved", true, "comment", "Fixed well, thank you");

        assertThat(call(null, HttpMethod.POST, url, happy).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        moveTo(idOf(ticket), "ASSIGNED", "IN_PROGRESS", "RESOLVED");
        assertThat(json(call(null, HttpMethod.GET, "/api/public/tickets/" + ticket, null))
                .get("feedbackOpen").asBoolean()).isTrue();

        ResponseEntity<String> ok = call(null, HttpMethod.POST, url, happy);
        assertThat(ok.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode t = json(ok);
        assertThat(t.get("status").asText()).isEqualTo("RESOLVED");
        assertThat(t.get("feedback")).hasSize(1);
        assertThat(t.get("feedbackOpen").asBoolean()).isFalse();

        assertThat(call(null, HttpMethod.POST, url, happy).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(call(null, HttpMethod.POST, url, Map.of("rating", 9, "resolved", true)).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        JsonNode officialView = json(call("pwd.official", HttpMethod.GET,
                "/api/complaints/" + idOf(ticket) + "/feedback", null));
        assertThat(officialView.get(0).get("rating").asInt()).isEqualTo(5);
    }

    @Test
    void notSolvedReopensWithANewDeadlineAndClimbsTheLadder() throws Exception {
        String ticket = fileAnonymously().get("ticketId").asText();
        long id = idOf(ticket);
        String url = "/api/public/tickets/" + ticket + "/feedback";

        moveTo(id, "ASSIGNED", "IN_PROGRESS", "RESOLVED");
        JsonNode first = json(call(null, HttpMethod.POST, url,
                Map.of("rating", 1, "resolved", false, "comment", "Still a pothole")));
        assertThat(first.get("status").asText()).isEqualTo("IN_PROGRESS");
        assertThat(first.get("escalationLevel").asInt()).isEqualTo(1);
        assertThat(first.get("responsible").asText()).isEqualTo("Supervisor, " + PWD);
        assertThat(first.get("reopenCount").asInt()).isEqualTo(1);
        assertThat(Instant.parse(first.get("slaDeadline").asText())).isAfter(Instant.now().plus(Duration.ofDays(2)));
        JsonNode timeline = first.get("timeline");
        assertThat(timeline.get(timeline.size() - 1).get("by").asText()).isEqualTo("Citizen feedback");

        moveTo(id, "RESOLVED");
        JsonNode second = json(call(null, HttpMethod.POST, url, Map.of("rating", 2, "resolved", false)));
        assertThat(second.get("escalationLevel").asInt()).isEqualTo(2);
        assertThat(second.get("responsible").asText()).isEqualTo("Municipal Commissioner");
        assertThat(second.get("feedback")).hasSize(2);

        Complaint stored = repository.findById(id).orElseThrow();
        assertThat(stored.getEscalatedTo()).isEqualTo("Municipal Commissioner");
        assertThat(stored.getResolvedAt()).isNull();
    }

    @Test
    void citizenPhotosAreCheckedByContentAndCapped() throws Exception {
        String ticket = fileAnonymously().get("ticketId").asText();
        String url = "/api/public/tickets/" + ticket + "/images";

        ResponseEntity<String> up = call(null, HttpMethod.POST, url, photo(PNG, "pothole.png"));
        assertThat(up.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        JsonNode img = json(up);
        assertThat(img.get("kind").asText()).isEqualTo("REPORT");
        assertThat(img.get("contentType").asText()).isEqualTo("image/png");

        ResponseEntity<byte[]> served = rest.getForEntity(img.get("url").asText(), byte[].class);
        assertThat(served.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(served.getHeaders().getContentType()).isEqualTo(MediaType.IMAGE_PNG);
        assertThat(served.getBody()).isEqualTo(PNG);

        assertThat(call(null, HttpMethod.POST, url, photo("<script>".getBytes(), "evil.jpg")).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        for (int i = 0; i < 4; i++) {
            assertThat(call(null, HttpMethod.POST, url, photo(PNG, "p.png")).getStatusCode()).isEqualTo(HttpStatus.CREATED);
        }
        assertThat(call(null, HttpMethod.POST, url, photo(PNG, "p.png")).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(json(call(null, HttpMethod.GET, "/api/public/tickets/" + ticket, null)).get("images")).hasSize(5);

        assertThat(rest.getForEntity("/api/public/images/../../etc/passwd", String.class).getStatusCode())
                .isNotEqualTo(HttpStatus.OK);
    }

    @Test
    void onlyTheOwningDepartmentsOfficialCanAddResolutionPhotos() throws Exception {
        long id = idOf(fileAnonymously().get("ticketId").asText());
        String url = "/api/complaints/" + id + "/images";

        ResponseEntity<String> ok = call("pwd.official", HttpMethod.POST, url, photo(PNG, "fixed.png"));
        assertThat(ok.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(json(ok).get("kind").asText()).isEqualTo("RESOLUTION");

        assertThat(call("sanitation.official", HttpMethod.POST, url, photo(PNG, "x.png")).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(call("citizen", HttpMethod.POST, url, photo(PNG, "x.png")).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(json(call("auditor", HttpMethod.GET, url, null))).hasSize(1);
    }

    @Test
    void otherCitizensNeverSeeSomeonesTicketId() throws Exception {
        fileAnonymously();
        ResponseEntity<String> own = call("citizen", HttpMethod.POST, "/api/complaints",
                Map.of("description", "Streetlight broken", "category", "STREETLIGHT", "latitude", 30.34, "longitude", 76.37));
        assertThat(json(own).get("ticketId").asText()).startsWith("UP-");

        for (JsonNode c : json(call("citizen", HttpMethod.GET, "/api/complaints", null))) {
            boolean mine = c.get("category").asText().equals("STREETLIGHT");
            assertThat(c.has("ticketId")).as("ticket visible for own complaint only").isEqualTo(mine);
        }
        for (JsonNode c : json(call("auditor", HttpMethod.GET, "/api/complaints", null))) {
            assertThat(c.get("ticketId").asText()).startsWith("UP-");
        }
        for (JsonNode m : json(call(null, HttpMethod.GET, "/api/public/complaints", null))) {
            assertThat(m.has("ticketId")).isFalse();
            assertThat(m.has("description")).isFalse();
        }
    }

    @Test
    void directoryListsEveryDepartmentWithItsDeadlinesAndEscalationPath() throws Exception {
        JsonNode depts = json(call(null, HttpMethod.GET, "/api/public/departments", null));
        assertThat(depts).hasSize(5);
        JsonNode pwd = null;
        for (JsonNode d : depts) {
            if (d.get("name").asText().equals(PWD)) {
                pwd = d;
            }
        }
        assertThat(pwd).isNotNull();
        assertThat(pwd.get("handles")).hasSize(2);
        assertThat(pwd.get("handles").get(0).get("slaHours").asLong()).isEqualTo(72);
        assertThat(pwd.get("escalation").get(1).get("holder").asText()).isEqualTo("Supervisor, " + PWD);
        assertThat(pwd.get("escalation").get(2).get("holder").asText()).isEqualTo("Municipal Commissioner");

        // The complaint form's live hint works without logging in.
        assertThat(call(null, HttpMethod.POST, "/api/classify", Map.of("description", "garbage everywhere"))
                .getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void supervisorWhoAlsoMissesTheDeadlineEscalatesToTheCommissionerOnce() throws Exception {
        Instant now = Instant.now();
        Complaint late = seedEscalated(now.minus(Duration.ofDays(4)));   // supervisor had 3 days and missed them
        Complaint recent = seedEscalated(now.minus(Duration.ofDays(1))); // supervisor still within the window

        JsonNode run = json(call("pwd.official", HttpMethod.POST, "/api/complaints/escalate-overdue", null));
        assertThat(run.get("complaintIds")).hasSize(1);
        assertThat(run.get("complaintIds").get(0).asLong()).isEqualTo(late.getId());
        assertThat(repository.findById(late.getId()).orElseThrow().getEscalatedTo()).isEqualTo("Municipal Commissioner");
        assertThat(repository.findById(recent.getId()).orElseThrow().getEscalationLevel()).isEqualTo(1);

        assertThat(json(call("pwd.official", HttpMethod.POST, "/api/complaints/escalate-overdue", null))
                .get("escalated").asInt()).isZero();
    }

    private Complaint seedEscalated(Instant escalatedAt) {
        Complaint c = new Complaint();
        c.setDescription("Pothole");
        c.setCategory(Category.POTHOLE);
        c.setDepartment(PWD);
        c.setStatus(Status.IN_PROGRESS);
        c.setLatitude(30.35);
        c.setLongitude(76.36);
        c.setCreatedAt(Instant.now().minus(Duration.ofDays(10)));
        c.setSlaDeadline(Instant.now().minus(Duration.ofDays(7)));
        c.setEscalationLevel(1);
        c.setEscalatedAt(escalatedAt);
        c.setEscalatedTo("Supervisor, " + PWD);
        return repository.save(c);
    }
}
