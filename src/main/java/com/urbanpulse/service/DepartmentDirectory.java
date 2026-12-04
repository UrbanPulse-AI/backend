package com.urbanpulse.service;

import com.urbanpulse.classifier.RoutingClassifier;
import com.urbanpulse.model.Category;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Which problem goes to which department, how long each has, and who it goes to
 * if it isn't solved. Built from the same routing rules, SLA policy and escalation
 * ladder the backend enforces, so the published directory can never drift from
 * what actually happens.
 */
@Component
public class DepartmentDirectory {

    private final RoutingClassifier routing;
    private final SlaPolicy sla;

    public DepartmentDirectory(RoutingClassifier routing, SlaPolicy sla) {
        this.routing = routing;
        this.sla = sla;
    }

    public record CategoryRule(Category category, long slaHours, String sla) {
    }

    public record Department(String name, List<CategoryRule> handles, List<EscalationLadder.Step> escalation) {
    }

    public List<Department> departments() {
        Map<String, List<CategoryRule>> byDept = new LinkedHashMap<>();
        for (Category c : Category.values()) {
            var window = sla.turnaroundFor(c);
            byDept.computeIfAbsent(routing.routeToDepartment(c), k -> new ArrayList<>())
                    .add(new CategoryRule(c, window.toHours(), TicketService.describe(window)));
        }
        List<Department> out = new ArrayList<>();
        byDept.forEach((name, rules) -> {
            String windows = rules.stream().map(r -> r.sla()).distinct().reduce((a, b) -> a + " / " + b).orElse("");
            out.add(new Department(name, List.copyOf(rules), EscalationLadder.steps(name, windows)));
        });
        return out;
    }
}
