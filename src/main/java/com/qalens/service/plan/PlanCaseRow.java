package com.qalens.service.plan;

import com.qalens.domain.CasePriority;

public record PlanCaseRow(Long caseId, String suiteName, String title, CasePriority priority, int versionNo) {
}
