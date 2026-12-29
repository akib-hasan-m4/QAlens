package com.qalens.service.ai;

import com.qalens.ai.ScenarioGenerator;
import com.qalens.ai.ScenarioResult;
import com.qalens.common.ResourceNotFoundException;
import com.qalens.domain.CoverageStatus;
import com.qalens.domain.ExecutionStatus;
import com.qalens.domain.Requirement;
import com.qalens.repository.RequirementRepository;
import com.qalens.repository.TraceabilityStore;
import com.qalens.repository.TracedCaseRow;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;

/** Suggests missing test scenarios for a coverage gap (M13). SQL decides what a gap is; the model only fills it. */
@Service
public class ScenarioService {

    private final RequirementRepository requirements;
    private final TraceabilityStore coverage;
    private final ScenarioGenerator generator;

    public ScenarioService(RequirementRepository requirements, TraceabilityStore coverage,
                           ScenarioGenerator generator) {
        this.requirements = requirements;
        this.coverage = coverage;
        this.generator = generator;
    }

    /** Not transactional: the model call can take a minute and must not hold a database connection. */
    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER')")
    public ScenarioSuggestions suggest(Long projectId, Long requirementId) {
        Requirement r = requirements.findByIdAndProjectId(requirementId, projectId)
                .orElseThrow(ResourceNotFoundException::new);
        List<TracedCaseRow> cases = coverage.cases(projectId, List.of(requirementId));
        boolean gap = coverage.status(projectId, requirementId).map(CoverageStatus::isGap).orElse(false);
        ScenarioResult result = gap
                ? generator.suggest(projectId, r.getExtKey(), r.getTitle(), r.getBody(),
                        cases.stream().map(TracedCaseRow::title).toList())
                : new ScenarioResult(false, List.of(), 0,
                        "This requirement is covered now, so it has no gap to fill. Reload the page to see its status.");
        return new ScenarioSuggestions(gap, result.ok(), result.message(), r.getId(), r.getExtKey(), r.getTitle(),
                count(cases, ExecutionStatus.UNTESTED), count(cases, ExecutionStatus.FAIL),
                count(cases, ExecutionStatus.BLOCKED), result.scenarios());
    }

    private static int count(List<TracedCaseRow> cases, ExecutionStatus status) {
        return (int) cases.stream().filter(c -> c.latest() == status).count();
    }
}
