package com.qalens.service.run;

import com.qalens.common.ResourceNotFoundException;
import com.qalens.common.RuleViolationException;
import com.qalens.domain.ExecutionStatus;
import com.qalens.domain.Milestone;
import com.qalens.domain.PlanCase;
import com.qalens.domain.TestCase;
import com.qalens.domain.TestCaseVersion;
import com.qalens.domain.TestExecution;
import com.qalens.domain.TestPlan;
import com.qalens.domain.TestRun;
import com.qalens.repository.AppUserRepository;
import com.qalens.repository.ExecutionRow;
import com.qalens.repository.ExecutionStatusCount;
import com.qalens.repository.MemberRow;
import com.qalens.repository.MilestoneRepository;
import com.qalens.repository.PlanCaseRepository;
import com.qalens.repository.TestCaseRepository;
import com.qalens.repository.TestCaseVersionRepository;
import com.qalens.repository.TestExecutionRepository;
import com.qalens.repository.TestPlanRepository;
import com.qalens.repository.TestRunRepository;
import com.qalens.repository.UserProjectRoleRepository;
import com.qalens.security.ProjectAccess;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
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
 * Runs live inside a project. Creating a run copies each selected case's current version id into its execution
 * (spec rule 2); nothing afterwards changes that id, so the board always shows what was actually scheduled.
 * Every method authorizes against the project first and then loads by id and project, so ids from another
 * project are simply not found.
 */
@Service
public class RunService {

    /** Upper bound on one run, so a forged request cannot ask for an unbounded insert. */
    public static final int MAX_CASES = 2000;

    /** Roles that may record results (spec section 8), and therefore may be assigned an execution. */
    static final Set<String> EXECUTING_ROLES = Set.of("ADMIN", "QA_LEAD", "TESTER");

    private final TestRunRepository runs;
    private final TestExecutionRepository executions;
    private final TestPlanRepository plans;
    private final PlanCaseRepository planCases;
    private final MilestoneRepository milestones;
    private final TestCaseRepository cases;
    private final TestCaseVersionRepository versions;
    private final UserProjectRoleRepository memberships;
    private final AppUserRepository users;
    private final ProjectAccess access;

    @SuppressWarnings("java:S107") // one collaborator per table the run screens read; a facade would only hide it
    public RunService(TestRunRepository runs, TestExecutionRepository executions, TestPlanRepository plans,
                      PlanCaseRepository planCases, MilestoneRepository milestones, TestCaseRepository cases,
                      TestCaseVersionRepository versions, UserProjectRoleRepository memberships,
                      AppUserRepository users, ProjectAccess access) {
        this.runs = runs;
        this.executions = executions;
        this.plans = plans;
        this.planCases = planCases;
        this.milestones = milestones;
        this.cases = cases;
        this.versions = versions;
        this.memberships = memberships;
        this.users = users;
        this.access = access;
    }

    /** Presentation hint for showing create, assign and close controls; the write methods enforce the same rule. */
    @Transactional(readOnly = true)
    public boolean mayEdit(Long projectId) {
        return access.hasRole(projectId, "ADMIN", "QA_LEAD", "TESTER");
    }

    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER', 'DEVELOPER', 'VIEWER')")
    @Transactional(readOnly = true)
    public List<RunSummary> list(Long projectId) {
        return summaries(projectId, runs.findByProjectIdOrderByIdDesc(projectId));
    }

    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER', 'DEVELOPER', 'VIEWER')")
    @Transactional(readOnly = true)
    public RunView view(Long projectId, Long runId) {
        TestRun run = scoped(projectId, runId);
        RunSummary summary = summaries(projectId, List.of(run)).get(0);
        List<ExecutionRow> rows = executions.findRows(run.getId());
        Map<Long, Integer> currentNo = currentVersionNumbers(rows.stream().map(ExecutionRow::getCaseId).toList());
        List<ExecutionView> board = rows.stream().map(r -> toView(r, currentNo)).toList();
        Milestone milestone = milestoneOf(projectId, run.getPlanId());
        return new RunView(summary, users.findDisplayNameById(run.getCreatedBy()).orElse("Unknown user"),
                milestone == null ? null : milestone.getId(), milestone == null ? null : milestone.getName(), board);
    }

    /** One run's summary line with its tally. */
    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER', 'DEVELOPER', 'VIEWER')")
    @Transactional(readOnly = true)
    public RunSummary summary(Long projectId, Long runId) {
        return summaries(projectId, List.of(scoped(projectId, runId))).get(0);
    }

    /** One execution with the steps of its frozen version, not of the case as it reads today. */
    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER', 'DEVELOPER', 'VIEWER')")
    @Transactional(readOnly = true)
    public ExecutionDetail execution(Long projectId, Long runId, Long executionId) {
        TestRun run = scoped(projectId, runId);
        ExecutionRow row = executions.findRow(run.getId(), executionId).orElseThrow(ResourceNotFoundException::new);
        TestCaseVersion frozen = versions.findByIdAndCaseId(row.getCaseVersionId(), row.getCaseId())
                .orElseThrow(ResourceNotFoundException::new);
        ExecutionView view = toView(row, currentVersionNumbers(List.of(row.getCaseId())));
        return new ExecutionDetail(summaries(projectId, List.of(run)).get(0), view, frozen.getPrecondition(),
                frozen.getSteps());
    }

    /** Members who may be assigned an execution: active, and holding a role that may record results. */
    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER')")
    @Transactional(readOnly = true)
    public List<AssigneeOption> assignees(Long projectId) {
        return memberships.findMembers(projectId).stream()
                .filter(RunService::mayExecute)
                .map(m -> new AssigneeOption(m.getUserId(), m.getDisplayName())).toList();
    }

    /**
     * Creates a run from a plan or from an ad-hoc selection and freezes each case at its current version. A plan or
     * case id outside the project is a 404 and nothing is created.
     */
    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER')")
    @Transactional
    public Long create(Long projectId, RunForm form) {
        boolean fromPlan = form.planId() != null;
        if (fromPlan && !form.caseIds().isEmpty()) {
            throw new RuleViolationException("Start a run from a plan or from picked test cases, not both.");
        }
        Collection<Long> caseIds = fromPlan ? planCaseIds(projectId, form.planId()) : pickedCaseIds(form.caseIds());
        Map<Long, TestCase> inProject = cases.findAllInProject(projectId).stream()
                .collect(Collectors.toMap(TestCase::getId, Function.identity()));
        if (!inProject.keySet().containsAll(caseIds)) {
            throw new ResourceNotFoundException();
        }

        TestRun run = runs.save(new TestRun(projectId, form.planId(), form.name(), form.buildRef(),
                ProjectAccess.currentUser().getId()));
        List<TestExecution> scheduled = new ArrayList<>(caseIds.size());
        for (Long caseId : caseIds) {
            Long frozenVersion = inProject.get(caseId).getCurrentVersionId();
            if (frozenVersion == null) {
                throw new IllegalStateException("Case " + caseId + " has no current version");
            }
            scheduled.add(new TestExecution(run.getId(), caseId, frozenVersion));
        }
        executions.saveAll(scheduled);
        return run.getId();
    }

    /**
     * Assigns the executions to a member who may record results, or clears the assignee when {@code assigneeId}
     * is null. Returns the number of executions changed. A closed run is a 409.
     */
    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER')")
    @Transactional
    public int assign(Long projectId, Long runId, List<Long> executionIds, Long assigneeId) {
        TestRun run = scoped(projectId, runId);
        run.requireOpen();
        Set<Long> wanted = new LinkedHashSet<>(executionIds == null ? List.of() : executionIds);
        wanted.remove(null);
        if (wanted.isEmpty()) {
            throw new RuleViolationException("Pick at least one test case to assign.");
        }
        if (assigneeId != null) {
            MemberRow member = memberships.findMembers(projectId).stream()
                    .filter(m -> m.getUserId().equals(assigneeId)).findFirst()
                    .orElseThrow(ResourceNotFoundException::new);
            if (!mayExecute(member)) {
                throw new RuleViolationException(
                        "Only active admins, QA leads and testers of this project can be assigned test cases.");
            }
        }
        List<TestExecution> found = executions.findByRunIdAndIdIn(run.getId(), wanted);
        if (found.size() != wanted.size()) {
            throw new ResourceNotFoundException();
        }
        found.forEach(e -> e.assignTo(assigneeId));
        return found.size();
    }

    /** Closes the run; closing a closed run is a 409. */
    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER')")
    @Transactional
    public void close(Long projectId, Long runId) {
        scoped(projectId, runId).close(OffsetDateTime.now());
    }

    /** Runs created from any of the plans, newest first, each with its tally; used by the milestone roll-up. */
    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER', 'DEVELOPER', 'VIEWER')")
    @Transactional(readOnly = true)
    public List<RunSummary> runsOfPlans(Long projectId, Collection<Long> planIds) {
        if (planIds.isEmpty()) {
            return List.of();
        }
        return summaries(projectId, runs.findByProjectIdAndPlanIdInOrderByIdDesc(projectId, planIds));
    }

    private List<Long> planCaseIds(Long projectId, Long planId) {
        TestPlan plan = plans.findByIdAndProjectId(planId, projectId).orElseThrow(ResourceNotFoundException::new);
        List<Long> ids = planCases.findByIdPlanIdOrderByPositionAsc(plan.getId()).stream()
                .map(PlanCase::getCaseId).toList();
        if (ids.isEmpty()) {
            throw new RuleViolationException("This plan has no test cases yet. Add some before starting a run.");
        }
        return ids;
    }

    private static boolean mayExecute(MemberRow member) {
        return Boolean.TRUE.equals(member.getActive()) && EXECUTING_ROLES.contains(member.getRoleName());
    }

    private static Set<Long> pickedCaseIds(List<Long> caseIds) {
        Set<Long> picked = new LinkedHashSet<>(caseIds);
        if (picked.isEmpty()) {
            throw new RuleViolationException("Pick at least one test case, or start the run from a plan.");
        }
        if (picked.size() > MAX_CASES) {
            throw new RuleViolationException("A run can hold at most " + MAX_CASES + " test cases.");
        }
        return picked;
    }

    private List<RunSummary> summaries(Long projectId, List<TestRun> found) {
        if (found.isEmpty()) {
            return List.of();
        }
        Map<Long, RunTally> tallies = tallies(found.stream().map(TestRun::getId).toList());
        Map<Long, String> planNames = plans.findByProjectIdOrderByIdDesc(projectId).stream()
                .collect(Collectors.toMap(TestPlan::getId, TestPlan::getName));
        return found.stream().map(r -> new RunSummary(r.getId(), r.getName(), r.getBuildRef(), r.getPlanId(),
                planNames.get(r.getPlanId()), r.getStatus(), r.getCreatedAt(), r.getClosedAt(),
                tallies.getOrDefault(r.getId(), RunTally.EMPTY))).toList();
    }

    private Map<Long, RunTally> tallies(List<Long> runIds) {
        Map<Long, Map<ExecutionStatus, Long>> byRun = new HashMap<>();
        for (ExecutionStatusCount c : executions.countByStatus(runIds)) {
            byRun.computeIfAbsent(c.getRunId(), k -> new EnumMap<>(ExecutionStatus.class))
                    .put(c.getStatus(), c.getTotal());
        }
        Map<Long, RunTally> out = new HashMap<>();
        byRun.forEach((runId, counts) -> out.put(runId, RunTally.of(counts)));
        return out;
    }

    private Milestone milestoneOf(Long projectId, Long planId) {
        if (planId == null) {
            return null;
        }
        return plans.findByIdAndProjectId(planId, projectId).map(TestPlan::getMilestoneId)
                .flatMap(id -> milestones.findByIdAndProjectId(id, projectId)).orElse(null);
    }

    private Map<Long, Integer> currentVersionNumbers(List<Long> caseIds) {
        if (caseIds.isEmpty()) {
            return Map.of();
        }
        return versions.currentVersionsOf(caseIds).stream()
                .collect(Collectors.toMap(TestCaseVersion::getCaseId, TestCaseVersion::getVersionNo));
    }

    private static ExecutionView toView(ExecutionRow r, Map<Long, Integer> currentNo) {
        return new ExecutionView(r.getExecutionId(), r.getCaseId(), r.getTitle(), r.getPriority(), r.getVersionNo(),
                currentNo.getOrDefault(r.getCaseId(), r.getVersionNo()), r.getStatus(), r.getAssigneeId(),
                r.getAssigneeName());
    }

    private TestRun scoped(Long projectId, Long runId) {
        return runs.findByIdAndProjectId(runId, projectId).orElseThrow(ResourceNotFoundException::new);
    }
}
