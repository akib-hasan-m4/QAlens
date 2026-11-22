package com.qalens.service.plan;

import java.time.OffsetDateTime;

/** {@code milestoneName} is null when the plan is not tied to a milestone. */
public record PlanSummary(Long id, String name, Long milestoneId, String milestoneName, long caseCount,
                          OffsetDateTime createdAt) {
}
