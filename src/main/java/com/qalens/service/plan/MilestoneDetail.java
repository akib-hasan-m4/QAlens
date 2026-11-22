package com.qalens.service.plan;

import com.qalens.service.run.RunSummary;
import java.util.List;

public record MilestoneDetail(MilestoneView milestone, List<PlanSummary> plans, List<RunSummary> runs) {

    public MilestoneDetail {
        plans = List.copyOf(plans);
        runs = List.copyOf(runs);
    }
}
