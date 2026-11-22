package com.qalens.service.plan;

import java.time.OffsetDateTime;
import java.util.List;

/** A plan and its cases in plan order, each shown at its current version. */
public record PlanView(Long id, String name, Long milestoneId, String milestoneName, OffsetDateTime createdAt,
                       List<PlanCaseRow> cases) {
}
