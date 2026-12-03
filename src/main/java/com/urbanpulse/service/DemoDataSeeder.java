package com.urbanpulse.service;

import com.urbanpulse.classifier.RoutingClassifier;
import com.urbanpulse.model.Category;
import com.urbanpulse.model.Complaint;
import com.urbanpulse.model.Status;
import com.urbanpulse.model.StatusHistoryEntry;
import com.urbanpulse.repository.ComplaintRepository;
import com.urbanpulse.repository.StatusHistoryRepository;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

/**
 * Loads sample complaints around Patiala when the app runs with the "demo"
 * profile, so the dashboard has something to show: duplicate clusters, overdue
 * items, and resolved complaints both on time and late. Never runs otherwise.
 */
@Component
@Profile("demo")
public class DemoDataSeeder implements ApplicationRunner {

    private final ComplaintRepository repository;
    private final RoutingClassifier routing;
    private final SlaPolicy sla;
    private final StatusHistoryRepository historyRepository;

    public DemoDataSeeder(ComplaintRepository repository, RoutingClassifier routing, SlaPolicy sla,
                          StatusHistoryRepository historyRepository) {
        this.repository = repository;
        this.routing = routing;
        this.sla = sla;
        this.historyRepository = historyRepository;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (repository.count() > 0) {
            return;
        }
        // Three reports of the same pothole (a duplicate cluster) + one far-away pothole.
        add("Big pothole near the Thapar main gate, bikes are skidding", Category.POTHOLE, 30.3549, 76.3641, Status.IN_PROGRESS, 4, null)
                .ticket("UP-PATHGATE");
        add("Deep hole in the road outside Thapar gate", Category.POTHOLE, 30.3551, 76.3643, Status.RECEIVED, 2, null);
        add("Gaddha on the road near main gate please fix", Category.POTHOLE, 30.3548, 76.3640, Status.RECEIVED, 1, null);
        add("Road caved in near Leela Bhawan chowk", Category.POTHOLE, 30.3330, 76.3980, Status.ASSIGNED, 1, null);
        // Two reports of overflowing garbage + a late-resolved one.
        add("Garbage not collected for a week near Model Town market", Category.GARBAGE, 30.3398, 76.3869, Status.RECEIVED, 6, null);
        add("Kachra utha nahi raha hai Model Town", Category.GARBAGE, 30.3399, 76.3871, Status.ASSIGNED, 3, null);
        add("Overflowing dustbin near the bus stand", Category.GARBAGE, 30.3250, 76.4000, Status.RESOLVED, 5, 4 * 24L);
        // Water, lights, drains, construction.
        add("Water pipeline burst on Rajpura road, water flowing on the street", Category.WATER_LEAKAGE, 30.3600, 76.3700, Status.IN_PROGRESS, 3, null);
        // Fixed ticket ids so the demo can track them and give feedback without filing first.
        add("Pipe leak near the park wasting water", Category.WATER_LEAKAGE, 30.3450, 76.3800, Status.RESOLVED, 3, 20L)
                .ticket("UP-WATER234");
        add("Streetlights are off on the whole lane at night", Category.STREETLIGHT, 30.3500, 76.3900, Status.RECEIVED, 2, null);
        add("Street light pole fell after the storm", Category.STREETLIGHT, 30.3380, 76.3750, Status.RESOLVED, 6, 30L)
                .ticket("UP-STREET56");
        add("Sewer overflowing, dirty water on the road near the market", Category.DRAINAGE, 30.3420, 76.3950, Status.IN_PROGRESS, 5, null);
        add("Blocked drain causing waterlogging in front of our house", Category.DRAINAGE, 30.3430, 76.3955, Status.RECEIVED, 1, null);
        add("New floors being built illegally without any permission", Category.ILLEGAL_CONSTRUCTION, 30.3480, 76.3780, Status.ASSIGNED, 8, null);
        add("Shop owner has encroached the footpath with a permanent structure", Category.ILLEGAL_CONSTRUCTION, 30.3350, 76.3850, Status.RECEIVED, 2, null);
    }

    /**
     * @param ageDays        how long ago the complaint was filed
     * @param resolvedAfterH hours after filing that it was resolved (only for RESOLVED); null otherwise
     */
    private Seeded add(String description, Category category, double lat, double lon,
                       Status status, int ageDays, Long resolvedAfterH) {
        Instant created = Instant.now().minus(Duration.ofDays(ageDays));
        Complaint c = new Complaint();
        c.setDescription(description);
        c.setCategory(category);
        c.setLatitude(lat);
        c.setLongitude(lon);
        c.setStatus(status);
        c.setCreatedAt(created);
        c.setDepartment(routing.routeToDepartment(category));
        c.setSlaDeadline(sla.deadlineFor(category, created));
        if (status == Status.RESOLVED && resolvedAfterH != null) {
            c.setResolvedAt(created.plus(Duration.ofHours(resolvedAfterH)));
        }
        Complaint saved = repository.save(c);
        writeHistory(saved, created, resolvedAfterH);
        return new Seeded(saved);
    }

    /** Lets a seeded complaint get a memorable ticket id instead of a random one. */
    private final class Seeded {
        private final Complaint complaint;

        Seeded(Complaint complaint) {
            this.complaint = complaint;
        }

        void ticket(String ticketId) {
            repository.updateTicketId(complaint.getId(), ticketId);
        }
    }

    /** Walk the lifecycle from RECEIVED up to the complaint's current status, spacing steps out in time. */
    private void writeHistory(Complaint c, Instant created, Long resolvedAfterH) {
        Status[] path = {Status.RECEIVED, Status.ASSIGNED, Status.IN_PROGRESS, Status.RESOLVED};
        int last = c.getStatus().ordinal();
        Instant at = created;
        for (int i = 0; i <= last; i++) {
            if (i > 0) {
                at = (path[i] == Status.RESOLVED && resolvedAfterH != null)
                        ? created.plus(Duration.ofHours(resolvedAfterH))
                        : at.plus(Duration.ofHours(3));
            }
            historyRepository.save(new StatusHistoryEntry(c.getId(), i == 0 ? null : path[i - 1], path[i], at, null));
        }
    }
}
