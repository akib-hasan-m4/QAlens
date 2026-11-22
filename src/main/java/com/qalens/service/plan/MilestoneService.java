package com.qalens.service.plan;

import com.qalens.common.ResourceNotFoundException;
import com.qalens.domain.Milestone;
import com.qalens.domain.TestPlan;
import com.qalens.repository.MilestoneRepository;
import com.qalens.repository.PlanCaseRepository;
import com.qalens.repository.TestPlanRepository;
import com.qalens.security.ProjectAccess;
import java.time.LocalDate;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Milestones live inside a project: every method authorizes against the project first and then loads by id and
 * project, so a milestone id from another project is simply not found.
 */
@Service
public class MilestoneService {

    private final MilestoneRepository milestones;
    private final TestPlanRepository plans;
    private final PlanCaseRepository planCases;
    private final ProjectAccess access;

    public MilestoneService(MilestoneRepository milestones, TestPlanRepository plans, PlanCaseRepository planCases,
                            ProjectAccess access) {
        this.milestones = milestones;
        this.plans = plans;
        this.planCases = planCases;
        this.access = access;
    }

    /** Presentation hint for showing edit controls; the write methods enforce the same rule. */
    @Transactional(readOnly = true)
    public boolean mayEdit(Long projectId) {
        return access.hasRole(projectId, "ADMIN", "QA_LEAD", "TESTER");
    }

    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER', 'DEVELOPER', 'VIEWER')")
    @Transactional(readOnly = true)
    public List<MilestoneView> list(Long projectId) {
        return milestones.findByProjectIdOrderByCompletedAscDueDateAscIdAsc(projectId).stream()
                .map(m -> rollUp(projectId, m)).toList();
    }

    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER', 'DEVELOPER', 'VIEWER')")
    @Transactional(readOnly = true)
    public MilestoneDetail view(Long projectId, Long milestoneId) {
        Milestone m = scoped(projectId, milestoneId);
        List<PlanSummary> inMilestone = plans.findByProjectIdAndMilestoneIdOrderByIdAsc(projectId, m.getId())
                .stream().map(p -> new PlanSummary(p.getId(), p.getName(), m.getId(), m.getName(),
                        planCases.countInPlan(p.getId()), p.getCreatedAt())).toList();
        return new MilestoneDetail(rollUp(m, inMilestone), inMilestone);
    }

    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER')")
    @Transactional
    public Long create(Long projectId, MilestoneForm form) {
        return milestones.save(new Milestone(projectId, form.name(), form.dueDate())).getId();
    }

    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER')")
    @Transactional
    public void update(Long projectId, Long milestoneId, MilestoneForm form) {
        scoped(projectId, milestoneId).edit(form.name(), form.dueDate(), form.completed());
    }

    private Milestone scoped(Long projectId, Long milestoneId) {
        return milestones.findByIdAndProjectId(milestoneId, projectId).orElseThrow(ResourceNotFoundException::new);
    }

    private MilestoneView rollUp(Long projectId, Milestone m) {
        List<TestPlan> inMilestone = plans.findByProjectIdAndMilestoneIdOrderByIdAsc(projectId, m.getId());
        long cases = inMilestone.stream().mapToLong(p -> planCases.countInPlan(p.getId())).sum();
        return view(m, inMilestone.size(), cases);
    }

    private MilestoneView rollUp(Milestone m, List<PlanSummary> inMilestone) {
        return view(m, inMilestone.size(), inMilestone.stream().mapToLong(PlanSummary::caseCount).sum());
    }

    private MilestoneView view(Milestone m, int planCount, long caseCount) {
        boolean overdue = !m.isCompleted() && m.getDueDate() != null && m.getDueDate().isBefore(LocalDate.now());
        return new MilestoneView(m.getId(), m.getName(), m.getDueDate(), m.isCompleted(), overdue, planCount,
                caseCount);
    }
}
