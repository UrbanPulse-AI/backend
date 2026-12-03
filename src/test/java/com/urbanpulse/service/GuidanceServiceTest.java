package com.urbanpulse.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanpulse.classifier.RoutingClassifier;
import com.urbanpulse.model.Category;
import com.urbanpulse.model.Complaint;
import com.urbanpulse.model.Status;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** Plain unit tests for guidance building and its data file. */
class GuidanceServiceTest {

    private final GuidanceService service = new GuidanceService(new ObjectMapper());
    private final RoutingClassifier routing = new RoutingClassifier();

    private Complaint complaint(Category category, String department) {
        Complaint c = new Complaint();
        c.setId(42L);
        c.setCategory(category);
        c.setDepartment(department);
        c.setStatus(Status.RECEIVED);
        c.setLatitude(30.354);
        c.setLongitude(76.366);
        c.setCreatedAt(Instant.parse("2026-10-08T10:00:00Z"));
        return c;
    }

    @Test
    void everyRoutableDepartmentHasItsOwnOfficeNotTheFallback() {
        String fallback = service.forComplaint(complaint(Category.POTHOLE, "No Such Department")).office().name();

        for (Category category : Category.values()) {
            Guidance g = service.forComplaint(complaint(category, routing.routeToDepartment(category)));
            assertThat(g.office().name()).as("office for %s", category).isNotEqualTo(fallback);
        }
    }

    @Test
    void unknownDepartmentFallsBackToTheDefaultOffice() {
        Guidance g = service.forComplaint(complaint(Category.POTHOLE, "No Such Department"));

        assertThat(g.office().name()).contains("Grievance Cell");
    }

    @Test
    void scriptAndChecklistAreFilledFromTheComplaint() {
        Guidance g = service.forComplaint(complaint(Category.WATER_LEAKAGE, "Water Supply Board"));

        assertThat(g.trackingId()).isEqualTo(42L);
        assertThat(g.script()).contains("42").contains("water leakage").contains("8 Oct 2026")
                .contains("30.35400, 76.36600").contains("received");
        assertThat(g.script()).doesNotContain("{").doesNotContain("}");
        assertThat(g.checklist()).anyMatch(item -> item.contains("42"));
        assertThat(g.checklist()).noneMatch(item -> item.contains("{"));
    }

    @Test
    void sampleDataIsFlaggedSoItIsNotMistakenForRealOfficeDetails() {
        Guidance g = service.forComplaint(complaint(Category.GARBAGE, "Sanitation Department"));

        assertThat(g.sampleData()).isTrue();
        assertThat(g.note()).contains("SAMPLE DATA");
        // The note is shown to citizens, so it must not carry developer instructions.
        assertThat(g.note()).doesNotContain("RoutingClassifier").doesNotContain("Replace");
    }

    @Test
    void theOfficeComesFromTheWardThatContainsTheComplaint() {
        Complaint north = complaint(Category.POTHOLE, "Public Works Department"); // 30.354, 76.366: Zone A
        Complaint south = complaint(Category.POTHOLE, "Public Works Department");
        south.setLatitude(30.325);
        south.setLongitude(76.400); // Zone D (near the bus stand)

        Guidance a = service.forComplaint(north);
        Guidance d = service.forComplaint(south);

        assertThat(a.ward()).contains("Zone A");
        assertThat(a.office().name()).contains("Zone A");
        assertThat(d.ward()).contains("Zone D");
        assertThat(d.office().name()).contains("Zone D");
    }

    @Test
    void outsideEveryWardFallsBackToTheDepartmentOffice() {
        Complaint far = complaint(Category.POTHOLE, "Public Works Department");
        far.setLatitude(28.61);
        far.setLongitude(77.21);

        Guidance g = service.forComplaint(far);

        assertThat(g.ward()).isNull();
        assertThat(g.office().name()).contains("Public Works Department").doesNotContain("Zone");
    }
}
