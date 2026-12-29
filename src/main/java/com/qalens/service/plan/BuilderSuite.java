package com.qalens.service.plan;

import com.qalens.domain.CasePriority;
import java.util.List;

/** One suite of the plan builder, in tree order, with its cases and whether each is in the plan. */
public record BuilderSuite(Long suiteId, String name, int depth, List<BuilderCase> cases) {

    public record BuilderCase(Long caseId, String title, CasePriority priority, boolean selected) {
    }
}
