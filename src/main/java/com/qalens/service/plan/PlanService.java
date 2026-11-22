package com.qalens.service.plan;

import com.qalens.common.ResourceNotFoundException;
import com.qalens.common.RuleViolationException;
import com.qalens.domain.Milestone;
import com.qalens.domain.PlanCase;
import com.qalens.domain.TestCase;
import com.qalens.domain.TestCaseVersion;
import com.qalens.domain.TestPlan;
import com.qalens.domain.TestSuite;
import com.qalens.repository.MilestoneRepository;
import com.qalens.repository.PlanCaseRepository;
import com.qalens.repository.TestCaseRepository;
import com.qalens.repository.TestCaseVersionRepository;
import com.qalens.repository.TestPlanRepository;
import com.qalens.repository.TestSuiteRepository;
import com.qalens.security.ProjectAccess;
import com.qalens.service.plan.BuilderSuite.BuilderCase;
import com.qalens.service.testcase.SuiteService;
import com.qalens.service.testcase.SuiteView;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Plans live inside a project. A plan selects cases, not versions: the version is frozen when a run is created
 * from the plan (M7), so a plan always shows each case at its current version.
 */
@Service
public class PlanService {

    /** Upper bound on one selection, so a forged request cannot ask for an unbounded insert. */
    public static final int MAX_CASES = 2000;

    private final TestPlanRepository plans;
    private final PlanCaseRepository planCases;
    private final MilestoneRepository milestones;
    private final TestCaseRepository cases;
    private final TestCaseVersionRepository versions;
    private final TestSuiteRepository suites;
    private final SuiteService suiteTree;
    private final ProjectAccess access;

    public PlanService(TestPlanRepository plans, PlanCaseRepository planCases, MilestoneRepository milestones,
                       TestCaseRepository cases, TestCaseVersionRepository versions, TestSuiteRepository suites,
                       SuiteService suiteTree, ProjectAccess access) {
        this.plans = plans;
        this.planCases = planCases;
        this.milestones = milestones;
        this.cases = cases;
        this.versions = versions;
        this.suites = suites;
        this.suiteTree = suiteTree;
        this.access = access;
    }

    /** Presentation hint for showing edit controls; the write methods enforce the same rule. */
    @Transactional(readOnly = true)
    public boolean mayEdit(Long projectId) {
        return access.hasRole(projectId, "ADMIN", "QA_LEAD", "TESTER");
    }

    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER', 'DEVELOPER', 'VIEWER')")
    @Transactional(readOnly = true)
    public List<PlanSummary> list(Long projectId) {
        Map<Long, String> milestoneNames = milestoneNames(projectId);
        return plans.findByProjectIdOrderByIdDesc(projectId).stream()
                .map(p -> new PlanSummary(p.getId(), p.getName(), p.getMilestoneId(),
                        milestoneNames.get(p.getMilestoneId()), planCases.countInPlan(p.getId()), p.getCreatedAt()))
                .toList();
    }

    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER', 'DEVELOPER', 'VIEWER')")
    @Transactional(readOnly = true)
    public PlanView view(Long projectId, Long planId) {
        TestPlan plan = scoped(projectId, planId);
        List<Long> caseIds = planCases.findByIdPlanIdOrderByPositionAsc(plan.getId()).stream()
                .map(PlanCase::getCaseId).toList();
        Map<Long, TestCaseVersion> current = currentVersions(caseIds);
        Map<Long, Long> suiteOfCase = cases.findAllInProject(projectId).stream()
                .collect(Collectors.toMap(TestCase::getId, TestCase::getSuiteId));
        Map<Long, String> suiteNames = suites.findByProjectIdOrderByPositionAscIdAsc(projectId).stream()
                .collect(Collectors.toMap(TestSuite::getId, TestSuite::getName));
        List<PlanCaseRow> rows = caseIds.stream().map(id -> {
            TestCaseVersion v = current.get(id);
            return new PlanCaseRow(id, suiteNames.get(suiteOfCase.get(id)), v.getTitle(), v.getPriority(),
                    v.getVersionNo());
        }).toList();
        return new PlanView(plan.getId(), plan.getName(), plan.getMilestoneId(),
                milestoneNames(projectId).get(plan.getMilestoneId()), plan.getCreatedAt(), rows);
    }

    /** Every suite of the project in tree order with its cases, marking those already in the plan. */
    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER')")
    @Transactional(readOnly = true)
    public List<BuilderSuite> builder(Long projectId, Long planId) {
        TestPlan plan = scoped(projectId, planId);
        Set<Long> selected = planCases.findByIdPlanIdOrderByPositionAsc(plan.getId()).stream()
                .map(PlanCase::getCaseId).collect(Collectors.toSet());
        return caseTree(projectId, selected);
    }

    /** The same suite tree with nothing ticked, for picking cases outside a plan (an ad-hoc run). */
    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER')")
    @Transactional(readOnly = true)
    public List<BuilderSuite> caseTree(Long projectId) {
        return caseTree(projectId, Set.of());
    }

    private List<BuilderSuite> caseTree(Long projectId, Set<Long> selected) {
        List<TestCase> all = cases.findAllInProject(projectId);
        Map<Long, TestCaseVersion> current = currentVersions(all.stream().map(TestCase::getId).toList());
        Map<Long, List<TestCase>> bySuite = all.stream().collect(Collectors.groupingBy(TestCase::getSuiteId));
        List<BuilderSuite> out = new ArrayList<>();
        for (SuiteView s : suiteTree.tree(projectId)) {
            List<BuilderCase> inSuite = bySuite.getOrDefault(s.id(), List.of()).stream().map(c -> {
                TestCaseVersion v = current.get(c.getId());
                return new BuilderCase(c.getId(), v.getTitle(), v.getPriority().name(), selected.contains(c.getId()));
            }).toList();
            out.add(new BuilderSuite(s.id(), s.name(), s.depth(), inSuite));
        }
        return out;
    }

    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER')")
    @Transactional
    public Long create(Long projectId, PlanForm form) {
        return plans.save(new TestPlan(projectId, form.name(), milestoneIn(projectId, form.milestoneId()))).getId();
    }

    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER')")
    @Transactional
    public void update(Long projectId, Long planId, PlanForm form) {
        scoped(projectId, planId).edit(form.name(), milestoneIn(projectId, form.milestoneId()));
    }

    /**
     * Replaces the plan's selection with {@code caseIds}, keeping their order and dropping repeats. Any id that is
     * not a case of this project is a 404 and nothing changes. Returns the number of cases now in the plan.
     */
    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER')")
    @Transactional
    public int setCases(Long projectId, Long planId, List<Long> caseIds) {
        TestPlan plan = scoped(projectId, planId);
        Set<Long> wanted = new LinkedHashSet<>(caseIds == null ? List.of() : caseIds);
        wanted.remove(null);
        if (wanted.size() > MAX_CASES) {
            throw new RuleViolationException("A plan can hold at most " + MAX_CASES + " cases");
        }
        Set<Long> inProject = cases.findAllInProject(projectId).stream().map(TestCase::getId)
                .collect(Collectors.toSet());
        if (!inProject.containsAll(wanted)) {
            throw new ResourceNotFoundException();
        }
        planCases.clearPlan(plan.getId());
        int position = 0;
        List<PlanCase> rows = new ArrayList<>();
        for (Long caseId : wanted) {
            rows.add(new PlanCase(plan.getId(), caseId, position++));
        }
        planCases.saveAll(rows);
        return rows.size();
    }

    /** Milestones of the project for a plan's milestone picker. */
    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER', 'DEVELOPER', 'VIEWER')")
    @Transactional(readOnly = true)
    public List<MilestoneOption> milestoneOptions(Long projectId) {
        return milestones.findByProjectIdOrderByCompletedAscDueDateAscIdAsc(projectId).stream()
                .map(m -> new MilestoneOption(m.getId(), m.getName(), m.isCompleted())).toList();
    }

    public record MilestoneOption(Long id, String name, boolean completed) {
    }

    private Long milestoneIn(Long projectId, Long milestoneId) {
        if (milestoneId == null) {
            return null;
        }
        return milestones.findByIdAndProjectId(milestoneId, projectId).map(Milestone::getId)
                .orElseThrow(ResourceNotFoundException::new);
    }

    private Map<Long, String> milestoneNames(Long projectId) {
        return milestones.findByProjectIdOrderByCompletedAscDueDateAscIdAsc(projectId).stream()
                .collect(Collectors.toMap(Milestone::getId, Milestone::getName));
    }

    private Map<Long, TestCaseVersion> currentVersions(List<Long> caseIds) {
        if (caseIds.isEmpty()) {
            return Map.of();
        }
        return versions.currentVersionsOf(caseIds).stream()
                .collect(Collectors.toMap(TestCaseVersion::getCaseId, Function.identity()));
    }

    private TestPlan scoped(Long projectId, Long planId) {
        return plans.findByIdAndProjectId(planId, projectId).orElseThrow(ResourceNotFoundException::new);
    }
}
