package com.qalens.service.plan;

import java.time.LocalDate;

/**
 * A milestone with its roll-up. Until runs exist (M7) the roll-up counts plans and the cases they select;
 * run status joins it once runs can be created from plans.
 */
public record MilestoneView(Long id, String name, LocalDate dueDate, boolean completed, boolean overdue,
                            int planCount, long caseCount) {
}
