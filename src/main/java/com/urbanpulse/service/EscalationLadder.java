package com.urbanpulse.service;

import java.util.List;

/**
 * Who answers for a complaint at each escalation level, and what moves it up.
 *
 * <ul>
 *   <li>Level 0: the department it was routed to, within the category's SLA.</li>
 *   <li>Level 1: the department's Supervisor. Reached when the SLA deadline passes
 *       (the SLA job), or when the citizen says a "resolved" complaint is not
 *       actually solved.</li>
 *   <li>Level 2: the Municipal Commissioner. Reached when the Supervisor also lets
 *       one more SLA window pass, or when the citizen rejects a resolution a
 *       second time.</li>
 * </ul>
 */
public final class EscalationLadder {

    public static final int TOP = 2;
    public static final String COMMISSIONER = "Municipal Commissioner";

    private EscalationLadder() {
    }

    /** The person or office responsible at {@code level} for a complaint of {@code department}. */
    public static String holder(int level, String department) {
        return switch (level) {
            case 0 -> department == null ? "Unassigned" : department;
            case 1 -> department == null ? "Supervisor" : "Supervisor, " + department;
            default -> COMMISSIONER;
        };
    }

    /** One rung of the ladder, for the public directory. */
    public record Step(int level, String holder, String trigger) {
    }

    public static List<Step> steps(String department, String slaText) {
        return List.of(
                new Step(0, holder(0, department), "Complaint filed; must be resolved within " + slaText),
                new Step(1, holder(1, department),
                        "SLA deadline missed, or the citizen says the \"resolved\" problem is not solved"),
                new Step(2, holder(2, department),
                        "Still open one more SLA window after reaching the Supervisor, "
                                + "or the citizen rejects the resolution a second time"));
    }
}
