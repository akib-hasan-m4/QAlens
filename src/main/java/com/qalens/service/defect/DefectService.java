package com.qalens.service.defect;

import com.qalens.common.InvalidTransitionException;
import com.qalens.common.LikeEscaper;
import com.qalens.common.ResourceNotFoundException;
import com.qalens.common.RuleViolationException;
import com.qalens.domain.Defect;
import com.qalens.domain.DefectPriority;
import com.qalens.domain.DefectSeverity;
import com.qalens.domain.DefectStatus;
import com.qalens.domain.DefectTransition;
import com.qalens.domain.DefectWorkflow;
import com.qalens.domain.ResultDefect;
import com.qalens.domain.ResultOutcome;
import com.qalens.domain.TestStep;
import com.qalens.repository.AppUserRepository;
import com.qalens.repository.DefectRepository;
import com.qalens.repository.DefectRow;
import com.qalens.repository.DefectTransitionRepository;
import com.qalens.repository.LinkedDefectRow;
import com.qalens.repository.MemberRow;
import com.qalens.repository.ResultContextRow;
import com.qalens.repository.ResultDefectRepository;
import com.qalens.repository.TestCaseVersionRepository;
import com.qalens.repository.UserProjectRoleRepository;
import com.qalens.security.ProjectAccess;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Defects (M9). Status changes only through {@link #transition}, which checks the move against
 * {@link DefectWorkflow} (illegal or stale moves are a 409, a role the table does not permit a 403) and records it in
 * the history. Every method authorizes against the project first and then loads by id and project, so ids from
 * another project are simply not found.
 */
@Service
public class DefectService {

    /** Roles that may file, edit and link defects (spec section 8); viewers only read. */
    static final Set<String> REPORTING_ROLES = Set.of("ADMIN", "QA_LEAD", "TESTER", "DEVELOPER");
    private static final int LIST_LIMIT = 500;
    private static final int LINK_CHOICES = 200;
    private static final int MAX_DUPLICATE_HOPS = 50;
    private static final Set<ResultOutcome> LINKABLE = EnumSet.of(ResultOutcome.FAIL, ResultOutcome.BLOCKED);

    private final DefectRepository defects;
    private final DefectTransitionRepository transitions;
    private final ResultDefectRepository links;
    private final TestCaseVersionRepository versions;
    private final UserProjectRoleRepository memberships;
    private final AppUserRepository users;
    private final ProjectAccess access;
    private final ApplicationEventPublisher events;

    public DefectService(DefectRepository defects, DefectTransitionRepository transitions,
                         ResultDefectRepository links, TestCaseVersionRepository versions,
                         UserProjectRoleRepository memberships, AppUserRepository users, ProjectAccess access,
                         ApplicationEventPublisher events) {
        this.defects = defects;
        this.transitions = transitions;
        this.links = links;
        this.versions = versions;
        this.memberships = memberships;
        this.users = users;
        this.access = access;
        this.events = events;
    }

    /** Presentation hint for showing the file, edit and link controls; the write methods enforce the same rule. */
    @Transactional(readOnly = true)
    public boolean mayReport(Long projectId) {
        return access.hasRole(projectId, REPORTING_ROLES.toArray(String[]::new));
    }

    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER', 'DEVELOPER', 'VIEWER')")
    @Transactional(readOnly = true)
    public List<DefectSummary> list(Long projectId, DefectFilter filter) {
        String pattern = filter.q() == null ? "%" : LikeEscaper.contains(filter.q());
        Long me = ProjectAccess.currentUser().getId();
        return defects.search(projectId, filter.statuses(), pattern, filter.mine(), me,
                PageRequest.of(0, LIST_LIMIT)).stream().map(DefectService::summary).toList();
    }

    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER', 'DEVELOPER', 'VIEWER')")
    @Transactional(readOnly = true)
    public DefectDetail view(Long projectId, Long id) {
        Defect d = scoped(projectId, id);
        DefectSummary duplicateOf = d.getDuplicateOfId() == null ? null
                : defects.findByIdAndProjectId(d.getDuplicateOfId(), projectId).map(o -> new DefectSummary(o.getId(),
                        o.getTitle(), o.getSeverity(), o.getPriority(), o.getComponent(), o.getStatus(), null, null,
                        o.getCreatedAt())).orElse(null);
        List<DefectSummary> duplicates = defects.findDuplicatesOf(projectId, d.getId()).stream()
                .map(DefectService::summary).toList();
        List<DefectDetail.HistoryEntry> history = transitions.findHistory(d.getId()).stream()
                .map(t -> new DefectDetail.HistoryEntry(t.getFromStatus(), t.getToStatus(), t.getComment(),
                        name(t.getChangedByName()), t.getChangedAt())).toList();
        List<LinkedResult> results = links.findResultsOf(projectId, d.getId()).stream()
                .map(DefectService::linked).toList();
        String role = memberships.findRoleName(ProjectAccess.currentUser().getId(), projectId).orElse("");
        return new DefectDetail(d.getId(), d.getTitle(), d.getDescription(), d.getSeverity(), d.getPriority(),
                d.getComponent(), d.getStatus(), d.getAssigneeId(),
                d.getAssigneeId() == null ? null : users.findDisplayNameById(d.getAssigneeId()).orElse(null),
                users.findDisplayNameById(d.getReporterId()).orElse("Unknown user"), d.getExternalRef(),
                d.getCreatedAt(), duplicateOf, duplicates, history, results,
                DefectWorkflow.targetsFor(d.getStatus(), role), d.getSourceRef());
    }

    /** Files a defect as NEW, reported by the caller; with {@code resultId} it is linked to that failing result. */
    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER', 'DEVELOPER')")
    @Transactional
    public Long create(Long projectId, DefectForm form) {
        return create(projectId, form, null);
    }

    /**
     * Files a defect; with {@code duplicateOfId} (chosen from the duplicate suggestions) it is then moved from NEW to
     * DUPLICATE through the same checks as any other transition, so a role that may not mark duplicates gets a 403
     * and nothing is filed.
     */
    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER', 'DEVELOPER')")
    @Transactional
    public Long create(Long projectId, DefectForm form, Long duplicateOfId) {
        ResultContextRow source = form.resultId() == null ? null : linkableResult(projectId, form.resultId());
        requireAssignable(projectId, form.assigneeId());
        Long me = ProjectAccess.currentUser().getId();
        Defect d = new Defect(projectId, me);
        apply(d, form);
        Defect saved = defects.save(d);
        if (source != null) {
            links.save(new ResultDefect(source.getResultId(), saved.getId()));
        }
        if (duplicateOfId != null) {
            DefectWorkflow.Transition move = DefectWorkflow.find(DefectStatus.NEW, DefectStatus.DUPLICATE)
                    .orElseThrow();
            String role = memberships.findRoleName(me, projectId).orElseThrow(ResourceNotFoundException::new);
            if (!move.roles().contains(role)) {
                throw new AccessDeniedException("Role " + role + " may not mark a defect as a duplicate");
            }
            Long original = original(projectId, saved, duplicateOfId);
            saved.moveTo(DefectStatus.DUPLICATE, original);
            transitions.save(new DefectTransition(saved.getId(), DefectStatus.NEW, DefectStatus.DUPLICATE,
                    "Marked as a duplicate when filed, from the duplicate suggestions.", me));
        }
        events.publishEvent(new DefectTextChanged(projectId, saved.getId(), saved.getTitle(),
                saved.getDescription()));
        return saved.getId();
    }

    /** Whether the caller's role may mark a NEW defect as a duplicate; a hint for showing that button. */
    @Transactional(readOnly = true)
    public boolean mayMarkDuplicate(Long projectId) {
        return DefectWorkflow.find(DefectStatus.NEW, DefectStatus.DUPLICATE)
                .map(m -> access.hasRole(projectId, m.roles().toArray(String[]::new))).orElse(false);
    }

    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER', 'DEVELOPER')")
    @Transactional
    public void update(Long projectId, Long id, DefectForm form) {
        Defect d = scoped(projectId, id);
        requireAssignable(projectId, form.assigneeId());
        apply(d, form);
        events.publishEvent(new DefectTextChanged(projectId, d.getId(), d.getTitle(), d.getDescription()));
    }

    /**
     * Moves a defect along the lifecycle. A move not in the table, or from a status the defect is no longer in, is
     * a 409 and changes nothing; a legal move the caller's role may not make is a 403. Marking a duplicate points
     * at the original: if the named defect is itself a duplicate, its original is used instead.
     */
    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER', 'DEVELOPER')")
    @Transactional
    public void transition(Long projectId, Long id, TransitionForm form) {
        Defect d = defects.findForUpdate(id, projectId).orElseThrow(ResourceNotFoundException::new);
        if (d.getStatus() != form.from()) {
            throw new InvalidTransitionException("This defect is now " + d.getStatus().label()
                    + ". Someone changed it after you opened the page.");
        }
        DefectWorkflow.Transition move = DefectWorkflow.find(d.getStatus(), form.to())
                .orElseThrow(() -> new InvalidTransitionException("A defect cannot move from "
                        + d.getStatus().label() + " to " + form.to().label() + "."));
        Long me = ProjectAccess.currentUser().getId();
        String role = memberships.findRoleName(me, projectId).orElseThrow(ResourceNotFoundException::new);
        if (!move.roles().contains(role)) {
            throw new AccessDeniedException("Role " + role + " may not move a defect to " + form.to());
        }
        Long original = form.to() == DefectStatus.DUPLICATE ? original(projectId, d, form.duplicateOfId()) : null;
        DefectStatus from = d.getStatus();
        d.moveTo(form.to(), original);
        transitions.save(new DefectTransition(d.getId(), from, form.to(), form.comment(), me));
    }

    /** Members a defect may be assigned to: active, and not view-only. */
    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER', 'DEVELOPER', 'VIEWER')")
    @Transactional(readOnly = true)
    public List<MemberOption> assignees(Long projectId) {
        return memberships.findMembers(projectId).stream().filter(DefectService::assignable)
                .map(m -> new MemberOption(m.getUserId(), m.getDisplayName())).toList();
    }

    /** A new-defect form filled in from a failing result: title, what happened, where, and the frozen steps. */
    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER', 'DEVELOPER')")
    @Transactional(readOnly = true)
    public DefectDraft draftFromResult(Long projectId, Long resultId) {
        ResultContextRow r = linkableResult(projectId, resultId);
        StringBuilder text = new StringBuilder();
        if (r.getComment() != null) {
            text.append(r.getComment()).append("\n\n");
        }
        text.append("Found in run \"").append(r.getRunName()).append('"');
        if (r.getBuildRef() != null) {
            text.append(", build ").append(r.getBuildRef());
        }
        text.append(", test case C").append(r.getCaseId()).append(" v").append(r.getVersionNo())
                .append(" (").append(r.getOutcome().name().toLowerCase()).append(").");
        List<TestStep> steps = versions.findByIdAndCaseId(r.getCaseVersionId(), r.getCaseId())
                .map(v -> v.getSteps() == null ? List.<TestStep>of() : v.getSteps()).orElse(List.of());
        if (!steps.isEmpty()) {
            text.append("\n\nSteps:");
            for (int i = 0; i < steps.size(); i++) {
                text.append("\n").append(i + 1).append(". ").append(steps.get(i).action())
                        .append(" (expected: ").append(steps.get(i).expected()).append(")");
            }
        }
        String title = r.getCaseTitle() + (r.getOutcome() == ResultOutcome.FAIL ? " fails" : " is blocked");
        DefectForm form = new DefectForm(title.length() > 500 ? title.substring(0, 500) : title,
                text.length() > 10000 ? text.substring(0, 10000) : text.toString(),
                DefectSeverity.MEDIUM, DefectPriority.MEDIUM, null, null, null,
                r.getResultId());
        return new DefectDraft(form, linked(r));
    }

    /** The failing result a new defect will be linked to, for showing on the form. */
    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER', 'DEVELOPER')")
    @Transactional(readOnly = true)
    public LinkedResult sourceResult(Long projectId, Long resultId) {
        return linked(linkableResult(projectId, resultId));
    }

    /** Links a failing or blocked result to an existing defect; returns false if they were already linked. */
    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER', 'DEVELOPER')")
    @Transactional
    public boolean link(Long projectId, Long resultId, Long defectId) {
        ResultContextRow r = linkableResult(projectId, resultId);
        Defect d = scoped(projectId, defectId);
        if (links.existsByIdResultIdAndIdDefectId(r.getResultId(), d.getId())) {
            return false;
        }
        links.save(new ResultDefect(r.getResultId(), d.getId()));
        return true;
    }

    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER', 'DEVELOPER')")
    @Transactional
    public void unlink(Long projectId, Long resultId, Long defectId) {
        Defect d = scoped(projectId, defectId);
        ResultContextRow r = links.findResult(projectId, resultId).orElseThrow(ResourceNotFoundException::new);
        if (links.deleteLink(r.getResultId(), d.getId()) == 0) {
            throw new ResourceNotFoundException();
        }
    }

    /** The defects linked to each of these results, for the execution page. */
    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER', 'DEVELOPER', 'VIEWER')")
    @Transactional(readOnly = true)
    public Map<Long, List<LinkedDefect>> defectsOfResults(Long projectId, Collection<Long> resultIds) {
        if (resultIds.isEmpty()) {
            return Map.of();
        }
        return links.findDefectsOf(projectId, resultIds).stream().collect(Collectors.groupingBy(
                LinkedDefectRow::getResultId, LinkedHashMap::new,
                Collectors.mapping(l -> new LinkedDefect(l.getDefectId(), l.getTitle(), l.getStatus()),
                        Collectors.toList())));
    }

    /** Open defects to offer when linking a result to an existing defect, newest first. */
    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER', 'DEVELOPER')")
    @Transactional(readOnly = true)
    public List<DefectSummary> linkChoices(Long projectId) {
        Set<DefectStatus> open = EnumSet.copyOf(Arrays.stream(DefectStatus.values()).filter(DefectStatus::isOpen)
                .toList());
        return defects.findInStatuses(projectId, open, PageRequest.of(0, LINK_CHOICES)).stream()
                .map(DefectService::summary).toList();
    }

    private Long original(Long projectId, Defect d, Long duplicateOfId) {
        if (duplicateOfId == null) {
            throw new RuleViolationException("Give the number of the defect this one duplicates.");
        }
        if (duplicateOfId.equals(d.getId())) {
            throw new RuleViolationException("A defect cannot be a duplicate of itself.");
        }
        Defect target = defects.findByIdAndProjectId(duplicateOfId, projectId)
                .orElseThrow(() -> new RuleViolationException("There is no defect D" + duplicateOfId
                        + " in this project."));
        for (int hops = 0; target.getStatus() == DefectStatus.DUPLICATE && hops < MAX_DUPLICATE_HOPS; hops++) {
            Long next = target.getDuplicateOfId();
            target = defects.findByIdAndProjectId(next, projectId).orElseThrow(ResourceNotFoundException::new);
        }
        if (target.getId().equals(d.getId())) {
            throw new RuleViolationException("D" + duplicateOfId
                    + " is already a duplicate of this defect, so this one cannot be its duplicate.");
        }
        return target.getId();
    }

    private ResultContextRow linkableResult(Long projectId, Long resultId) {
        ResultContextRow r = links.findResult(projectId, resultId).orElseThrow(ResourceNotFoundException::new);
        if (!LINKABLE.contains(r.getOutcome())) {
            throw new RuleViolationException("Only failed or blocked results can be linked to a defect.");
        }
        return r;
    }

    private void requireAssignable(Long projectId, Long assigneeId) {
        if (assigneeId == null) {
            return;
        }
        MemberRow member = memberships.findMembers(projectId).stream()
                .filter(m -> m.getUserId().equals(assigneeId)).findFirst()
                .orElseThrow(() -> new RuleViolationException("The assignee must be a member of this project."));
        if (!assignable(member)) {
            throw new RuleViolationException("Defects can only be assigned to active members who are not viewers.");
        }
    }

    private static boolean assignable(MemberRow m) {
        return Boolean.TRUE.equals(m.getActive()) && REPORTING_ROLES.contains(m.getRoleName());
    }

    private static void apply(Defect d, DefectForm form) {
        d.edit(form.title(), form.description(), form.severity(), form.priority(), form.component(),
                form.assigneeId(), form.externalRef());
    }

    private Defect scoped(Long projectId, Long id) {
        return defects.findByIdAndProjectId(id, projectId).orElseThrow(ResourceNotFoundException::new);
    }

    private static DefectSummary summary(DefectRow r) {
        return new DefectSummary(r.getId(), r.getTitle(), r.getSeverity(), r.getPriority(), r.getComponent(),
                r.getStatus(), r.getAssigneeName(), r.getReporterName(), r.getCreatedAt());
    }

    private static LinkedResult linked(ResultContextRow r) {
        return new LinkedResult(r.getResultId(), r.getOutcome(), r.getComment(), r.getExecutedAt(), r.getRunId(),
                r.getRunName(), r.getBuildRef(), r.getExecutionId(), r.getCaseId(), r.getVersionNo(),
                r.getCaseTitle());
    }

    private static String name(String displayName) {
        return displayName == null ? "Unknown user" : displayName;
    }
}
