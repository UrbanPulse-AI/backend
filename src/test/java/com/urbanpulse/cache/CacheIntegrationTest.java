package com.urbanpulse.cache;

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
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Stats and cluster caching with login on: officials never share cached data
 * across departments, and every kind of change clears the cache after it commits.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:cache-test;DB_CLOSE_DELAY=-1;MODE=PostgreSQL")
@ActiveProfiles({"test", "secure"})
class CacheIntegrationTest {

    private static final String PWD = "Public Works Department";
    private static final String SANITATION = "Sanitation Department";

    @Autowired
    private TestRestTemplate rest;
    @Autowired
    private ComplaintRepository repository;
    @Autowired
    private CacheManager cacheManager;
    @Autowired
    private TransactionTemplate tx;
    @Autowired
    private ObjectMapper mapper;
    @Autowired
    private DataVersion version;
    @Autowired
    private SafeCache safeCache;

    /** The key as stored now: entries are filed under the current data version. */
    private String k(String key) {
        return SafeCache.versioned(version.current(), key);
    }

    @BeforeEach
    void seed() {
        repository.deleteAll();
        cacheManager.getCache(CacheNames.STATS).clear();
        cacheManager.getCache(CacheNames.CLUSTERS).clear();
        // Two Public Works potholes 20 m apart, two Sanitation garbage reports 20 m apart.
        save(Category.POTHOLE, PWD, 30.35000, 76.36000, Duration.ofDays(2));
        save(Category.POTHOLE, PWD, 30.35018, 76.36000, Duration.ofDays(2));
        save(Category.GARBAGE, SANITATION, 30.36000, 76.37000, Duration.ofDays(2));
        save(Category.GARBAGE, SANITATION, 30.36018, 76.37000, Duration.ofDays(2));
        save(Category.GARBAGE, SANITATION, 30.40000, 76.40000, Duration.ofDays(2));
    }

    private Complaint save(Category category, String department, double lat, double lon, Duration deadlineIn) {
        Complaint c = new Complaint();
        c.setDescription(category + " report");
        c.setCategory(category);
        c.setDepartment(department);
        c.setStatus(Status.RECEIVED);
        c.setLatitude(lat);
        c.setLongitude(lon);
        c.setCreatedAt(Instant.now().minus(Duration.ofDays(1)));
        c.setSlaDeadline(Instant.now().plus(deadlineIn));
        return repository.save(c);
    }

    private ResponseEntity<String> call(String user, String password, HttpMethod method, String url, Object body) {
        HttpHeaders headers = new HttpHeaders();
        if (user != null) {
            headers.setBasicAuth(user, password);
        }
        headers.setContentType(MediaType.APPLICATION_JSON);
        return rest.exchange(url, method, new HttpEntity<>(body, headers), String.class);
    }

    private JsonNode stats(String user, String password) throws Exception {
        ResponseEntity<String> r = call(user, password, HttpMethod.GET, "/api/complaints/stats", null);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);
        return mapper.readTree(r.getBody());
    }

    private JsonNode clusters(String user, String password, int radius) throws Exception {
        ResponseEntity<String> r = call(user, password, HttpMethod.GET, "/api/complaints/clusters?radiusMeters=" + radius, null);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);
        return mapper.readTree(r.getBody());
    }

    private Cache stats() {
        return cacheManager.getCache(CacheNames.STATS);
    }

    @Test
    void anOfficialNeverSeesAnotherDepartmentsCachedStats() throws Exception {
        JsonNode pwd = stats("pwd.official", "pwd-demo");
        JsonNode sanitation = stats("sanitation.official", "sanitation-demo");
        JsonNode auditor = stats("auditor", "auditor-demo");
        JsonNode pwdAgain = stats("pwd.official", "pwd-demo");

        assertThat(pwd.get("total").asLong()).isEqualTo(2);
        assertThat(pwd.get("byDepartment").fieldNames()).toIterable().containsExactly(PWD);
        assertThat(sanitation.get("total").asLong()).isEqualTo(3);
        assertThat(sanitation.get("byDepartment").fieldNames()).toIterable().containsExactly(SANITATION);
        assertThat(auditor.get("total").asLong()).isEqualTo(5);
        assertThat(pwdAgain).isEqualTo(pwd);

        // One entry per visibility scope, nothing else.
        assertThat(stats().get(k("dept:" + PWD))).isNotNull();
        assertThat(stats().get(k("dept:" + SANITATION))).isNotNull();
        assertThat(stats().get(k("all"))).isNotNull();
    }

    @Test
    void theCacheReallyServesRepeatCalls() throws Exception {
        stats("pwd.official", "pwd-demo");
        // Plant a marker under the key; a cache hit returns it instead of reading the database.
        stats().put(k("dept:" + PWD), new com.urbanpulse.api.ComplaintStats(999, Map.of(), Map.of(), Map.of(), 0, 0, 0, 0, null));

        assertThat(stats("pwd.official", "pwd-demo").get("total").asLong()).isEqualTo(999);
        assertThat(stats("sanitation.official", "sanitation-demo").get("total").asLong()).isEqualTo(3);
    }

    @Test
    void clustersAreKeyedByDepartmentAndRadius() throws Exception {
        JsonNode pwd = clusters("pwd.official", "pwd-demo", 50);
        JsonNode sanitation = clusters("sanitation.official", "sanitation-demo", 50);
        JsonNode sanitationTiny = clusters("sanitation.official", "sanitation-demo", 5);

        assertThat(pwd).hasSize(1);
        assertThat(pwd.get(0).get("category").asText()).isEqualTo("POTHOLE");
        assertThat(sanitation).hasSize(1);
        assertThat(sanitation.get(0).get("category").asText()).isEqualTo("GARBAGE");
        assertThat(sanitationTiny).isEmpty();

        Cache clusters = cacheManager.getCache(CacheNames.CLUSTERS);
        assertThat(clusters.get(k("dept:" + PWD + "|r=50"))).isNotNull();
        assertThat(clusters.get(k("dept:" + SANITATION + "|r=50"))).isNotNull();
        assertThat(clusters.get(k("dept:" + SANITATION + "|r=5"))).isNotNull();
    }

    @Test
    void creatingAComplaintClearsTheCache() throws Exception {
        assertThat(stats("auditor", "auditor-demo").get("total").asLong()).isEqualTo(5);

        ResponseEntity<String> created = call(null, null, HttpMethod.POST, "/api/public/complaints",
                Map.of("description", "Big pothole near the gate", "category", "POTHOLE",
                        "latitude", 30.351, "longitude", 76.361));
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        assertThat(stats().get(k("all"))).isNull();
        assertThat(stats("auditor", "auditor-demo").get("total").asLong()).isEqualTo(6);
    }

    @Test
    void aStatusChangeClearsTheCache() throws Exception {
        Long id = repository.findAll().stream().filter(c -> PWD.equals(c.getDepartment())).findFirst().orElseThrow().getId();
        assertThat(stats("pwd.official", "pwd-demo").get("byStatus").get("ASSIGNED").asLong()).isZero();

        ResponseEntity<String> r = call("pwd.official", "pwd-demo", HttpMethod.PATCH,
                "/api/complaints/" + id + "/status", Map.of("status", "ASSIGNED"));
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);

        assertThat(stats("pwd.official", "pwd-demo").get("byStatus").get("ASSIGNED").asLong()).isEqualTo(1);
    }

    @Test
    void notSolvedFeedbackClearsTheCache() throws Exception {
        Complaint resolved = save(Category.POTHOLE, PWD, 30.30, 76.30, Duration.ofDays(2));
        resolved.setStatus(Status.RESOLVED);
        resolved.setResolvedAt(Instant.now());
        resolved = repository.save(resolved);
        assertThat(stats("pwd.official", "pwd-demo").get("byStatus").get("RESOLVED").asLong()).isEqualTo(1);

        ResponseEntity<String> r = call(null, null, HttpMethod.POST,
                "/api/public/tickets/" + resolved.getTicketId() + "/feedback",
                Map.of("rating", 1, "resolved", false, "comment", "still broken"));
        assertThat(r.getStatusCode().is2xxSuccessful()).isTrue();

        JsonNode after = stats("pwd.official", "pwd-demo");
        assertThat(after.get("byStatus").get("RESOLVED").asLong()).isZero();
        assertThat(after.get("byStatus").get("IN_PROGRESS").asLong()).isEqualTo(1);
    }

    @Test
    void escalationClearsTheCache() throws Exception {
        save(Category.POTHOLE, PWD, 30.20, 76.20, Duration.ofDays(-1)); // already overdue
        assertThat(stats("pwd.official", "pwd-demo").get("escalated").asLong()).isZero();

        ResponseEntity<String> r = call("pwd.official", "pwd-demo", HttpMethod.POST,
                "/api/complaints/escalate-overdue", null);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);

        assertThat(stats("pwd.official", "pwd-demo").get("escalated").asLong()).isEqualTo(1);
    }

    @Test
    void theCacheIsClearedOnlyAfterTheTransactionCommits() throws Exception {
        stats("auditor", "auditor-demo");

        tx.executeWithoutResult(status -> {
            save(Category.POTHOLE, PWD, 30.25, 76.25, Duration.ofDays(2));
            // Inside the transaction the old entry is still there: clearing now would let a
            // concurrent reader re-cache the pre-commit rows.
            assertThat(stats().get(k("all"))).isNotNull();
        });

        assertThat(stats().get(k("all"))).isNull();
    }

    @Test
    void aRolledBackChangeDoesNotClearTheCache() throws Exception {
        stats("auditor", "auditor-demo");

        tx.executeWithoutResult(status -> {
            save(Category.POTHOLE, PWD, 30.25, 76.25, Duration.ofDays(2));
            status.setRollbackOnly();
        });

        assertThat(stats().get(k("all"))).isNotNull();
        assertThat(stats("auditor", "auditor-demo").get("total").asLong()).isEqualTo(5);
    }

    @Test
    void aValueComputedFromRowsThatChangedMeanwhileIsNeverServed() throws Exception {
        // A slow reader: it starts on the current version, a change commits while it is
        // still computing, and then it stores what it computed from the old rows.
        com.urbanpulse.api.ComplaintStats stale =
                new com.urbanpulse.api.ComplaintStats(999, Map.of(), Map.of(), Map.of(), 0, 0, 0, 0, null);
        safeCache.getOrLoadVersioned(CacheNames.STATS, "all", () -> {
            save(Category.POTHOLE, PWD, 30.25, 76.25, Duration.ofDays(2)); // commits, bumps the version
            return stale;
        });

        // With delete-on-change, 999 would now be served for up to the TTL.
        assertThat(stats("auditor", "auditor-demo").get("total").asLong()).isEqualTo(6);
    }
}
