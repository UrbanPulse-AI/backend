package com.urbanpulse.api;

import com.urbanpulse.model.Category;
import com.urbanpulse.model.Complaint;
import com.urbanpulse.repository.ComplaintRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Category inference on POST /api/complaints and the POST /api/classify preview. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ClassificationIntegrationTest {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private ComplaintRepository repository;

    @BeforeEach
    void cleanDatabase() {
        repository.deleteAll();
    }

    @Test
    void omittedCategoryIsInferredFromDescription() {
        Map<String, Object> body = Map.of(
                "description", "Water pipeline burst on the main road, water leaking everywhere",
                "latitude", 30.35, "longitude", 76.36);

        ResponseEntity<Complaint> response = rest.postForEntity("/api/complaints", body, Complaint.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        Complaint saved = response.getBody();
        assertThat(saved.getCategory()).isEqualTo(Category.WATER_LEAKAGE);
        assertThat(saved.getCategoryConfidence()).isNotNull().isGreaterThanOrEqualTo(0.5);
        assertThat(saved.getDepartment()).isEqualTo("Water Supply Board");
        assertThat(saved.getSlaDeadline()).isNotNull();
    }

    @Test
    void explicitCategoryWinsAndHasNoConfidence() {
        // Description reads like garbage, but the citizen explicitly chose DRAINAGE: respect it.
        Map<String, Object> body = Map.of(
                "description", "Garbage and rubbish piled up near the nala",
                "category", "DRAINAGE", "latitude", 30.35, "longitude", 76.36);

        Complaint saved = rest.postForEntity("/api/complaints", body, Complaint.class).getBody();

        assertThat(saved.getCategory()).isEqualTo(Category.DRAINAGE);
        assertThat(saved.getCategoryConfidence()).isNull();
    }

    @Test
    void unclearDescriptionWithoutCategoryReturns400AskingForCategory() {
        Map<String, Object> body = Map.of(
                "description", "Something is wrong near my house",
                "latitude", 30.35, "longitude", 76.36);

        ResponseEntity<String> response = rest.postForEntity("/api/complaints", body, String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("category is required").contains("Please choose a category");
        assertThat(repository.count()).isZero();
    }

    @Test
    void classifyEndpointSuggestsCategoryDepartmentAndScores() {
        Map<String, Object> body = Map.of("description", "Streetlight is not working and the lane is dark at night");

        ResponseEntity<ClassifyResponse> response = rest.postForEntity("/api/classify", body, ClassifyResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        ClassifyResponse r = response.getBody();
        assertThat(r.category()).isEqualTo(Category.STREETLIGHT);
        assertThat(r.confident()).isTrue();
        assertThat(r.department()).isEqualTo("Electrical / Street Lighting");
        assertThat(r.scores()).hasSize(Category.values().length);
    }

    @Test
    void classifyEndpointRejectsBlankDescription() {
        ResponseEntity<String> response =
                rest.postForEntity("/api/classify", Map.of("description", " "), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void classifyDoesNotCreateAComplaint() {
        rest.postForEntity("/api/classify", Map.of("description", "Pothole on the road"), ClassifyResponse.class);

        assertThat(repository.count()).isZero();
    }
}
