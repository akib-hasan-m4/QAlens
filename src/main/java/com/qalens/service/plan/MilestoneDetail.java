package com.qalens.service.plan;

import java.util.List;

public record MilestoneDetail(MilestoneView milestone, List<PlanSummary> plans) {
}
