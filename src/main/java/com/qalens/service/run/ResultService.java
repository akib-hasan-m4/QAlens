package com.qalens.service.run;

import com.qalens.common.ResourceNotFoundException;
import com.qalens.common.RuleViolationException;
import com.qalens.domain.ExecutionStatus;
import com.qalens.domain.ResultAttachment;
import com.qalens.domain.TestExecution;
import com.qalens.domain.TestResult;
import com.qalens.domain.TestRun;
import com.qalens.repository.AssigneeStatusCount;
import com.qalens.repository.ResultAttachmentRepository;
import com.qalens.repository.ResultRow;
import com.qalens.repository.TestExecutionRepository;
import com.qalens.repository.TestResultRepository;
import com.qalens.repository.TestRunRepository;
import com.qalens.security.ProjectAccess;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Results and evidence (M8). A result is appended for every attempt and moves its execution's status; nothing edits
 * or deletes a result or its evidence. Results are recorded only while the run is open (409 afterwards) and only by
 * roles that may execute (spec section 8). An upload is all or nothing: every file is checked for size and type
 * before the result or any attachment is saved.
 */
@Service
public class ResultService {

    /** Files per request, and evidence files per result. */
    public static final int MAX_FILES_PER_UPLOAD = 10;
    public static final int MAX_FILES_PER_RESULT = 20;
    private static final int RECENT = 20;

    private final TestRunRepository runs;
    private final TestExecutionRepository executions;
    private final TestResultRepository results;
    private final ResultAttachmentRepository attachments;
    private final RunService runService;
    private final EvidenceStore store;

    public ResultService(TestRunRepository runs, TestExecutionRepository executions, TestResultRepository results,
                         ResultAttachmentRepository attachments, RunService runService, EvidenceStore store) {
        this.runs = runs;
        this.executions = executions;
        this.results = results;
        this.attachments = attachments;
        this.runService = runService;
        this.store = store;
    }

    /** Appends a result, sets the execution's status to its outcome and attaches the files. */
    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER')")
    @Transactional
    public RecordedResult record(Long projectId, Long runId, Long executionId, ResultForm form,
                                 List<UploadedFile> files) {
        TestRun run = scopedRun(projectId, runId);
        run.requireOpen();
        TestExecution execution = scopedExecution(run, executionId);
        List<Accepted> accepted = stageAll(files, 0);
        try {
            TestResult result = results.save(new TestResult(execution.getId(), form.outcome(), form.comment(),
                    form.elapsedMs(), ProjectAccess.currentUser().getId()));
            execution.record(form.outcome());
            int[] counts = attachAll(result.getId(), accepted);
            return new RecordedResult(result.getId(), counts[0], counts[1], nextUntested(run.getId(), executionId));
        } finally {
            accepted.forEach(a -> store.discard(a.staged()));
        }
    }

    /** Adds evidence to a result already recorded; the result itself does not change. */
    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER')")
    @Transactional
    public RecordedResult attach(Long projectId, Long runId, Long executionId, Long resultId,
                                 List<UploadedFile> files) {
        TestRun run = scopedRun(projectId, runId);
        run.requireOpen();
        TestExecution execution = scopedExecution(run, executionId);
        TestResult result = results.findByIdAndExecutionId(resultId, execution.getId())
                .orElseThrow(ResourceNotFoundException::new);
        if (files.isEmpty()) {
            throw new RuleViolationException("Choose at least one file to attach.");
        }
        List<Accepted> accepted = stageAll(files, attachments.countByResultId(result.getId()));
        try {
            int[] counts = attachAll(result.getId(), accepted);
            return new RecordedResult(result.getId(), counts[0], counts[1], null);
        } finally {
            accepted.forEach(a -> store.discard(a.staged()));
        }
    }

    /** 404 unless the result belongs to this execution of this run of this project. */
    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER', 'DEVELOPER', 'VIEWER')")
    @Transactional(readOnly = true)
    public void requireResult(Long projectId, Long runId, Long executionId, Long resultId) {
        TestExecution execution = scopedExecution(scopedRun(projectId, runId), executionId);
        results.findByIdAndExecutionId(resultId, execution.getId()).orElseThrow(ResourceNotFoundException::new);
    }

    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER', 'DEVELOPER', 'VIEWER')")
    @Transactional(readOnly = true)
    public ExecutionResults history(Long projectId, Long runId, Long executionId) {
        TestRun run = scopedRun(projectId, runId);
        TestExecution execution = scopedExecution(run, executionId);
        List<ResultRow> rows = results.findRows(execution.getId());
        Map<Long, List<AttachmentView>> files = attachmentsOf(rows.stream().map(ResultRow::getResultId).toList());
        List<ResultView> views = rows.stream().map(r -> new ResultView(r.getResultId(), r.getOutcome(),
                r.getComment(), r.getElapsedMs(), name(r.getExecutedByName()), r.getExecutedAt(),
                files.getOrDefault(r.getResultId(), List.of()))).toList();
        return new ExecutionResults(views, nextUntested(run.getId(), executionId));
    }

    /** One evidence file, found only through its result, execution, run and project. */
    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER', 'DEVELOPER', 'VIEWER')")
    @Transactional(readOnly = true)
    public EvidenceFile evidence(Long projectId, Long runId, Long executionId, Long resultId, Long attachmentId) {
        TestRun run = scopedRun(projectId, runId);
        TestExecution execution = scopedExecution(run, executionId);
        TestResult result = results.findByIdAndExecutionId(resultId, execution.getId())
                .orElseThrow(ResourceNotFoundException::new);
        ResultAttachment file = attachments.findByIdAndResultId(attachmentId, result.getId())
                .orElseThrow(ResourceNotFoundException::new);
        return new EvidenceFile(file.getFilename(), file.getContentType(), file.getSizeBytes(),
                store.open(file.getStoragePath()));
    }

    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER', 'DEVELOPER', 'VIEWER')")
    @Transactional(readOnly = true)
    public RunProgress progress(Long projectId, Long runId) {
        TestRun run = scopedRun(projectId, runId);
        RunSummary summary = runService.summary(projectId, run.getId());

        Map<Long, String> names = new LinkedHashMap<>();
        Map<Long, Map<ExecutionStatus, Long>> counts = new LinkedHashMap<>();
        for (AssigneeStatusCount c : executions.countByAssigneeAndStatus(run.getId())) {
            names.put(c.getAssigneeId(), c.getAssigneeName());
            counts.computeIfAbsent(c.getAssigneeId(), k -> new EnumMap<>(ExecutionStatus.class))
                    .put(c.getStatus(), c.getTotal());
        }
        List<RunProgress.AssigneeProgress> byAssignee = new ArrayList<>();
        counts.forEach((id, byStatus) -> byAssignee.add(
                new RunProgress.AssigneeProgress(id, id == null ? null : name(names.get(id)), RunTally.of(byStatus))));
        // Named people alphabetically, the unassigned row last.
        byAssignee.sort((a, b) -> a.assigneeId() == null ? 1 : b.assigneeId() == null ? -1
                : a.name().compareToIgnoreCase(b.name()));

        List<RunProgress.RecentResult> recent = results.findRecentInRun(run.getId(), PageRequest.of(0, RECENT))
                .stream().map(r -> new RunProgress.RecentResult(r.getResultId(), r.getExecutionId(), r.getCaseId(),
                        r.getTitle(), r.getOutcome(), name(r.getExecutedByName()), r.getExecutedAt())).toList();
        return new RunProgress(summary, byAssignee, results.countInRun(run.getId()),
                results.sumElapsedInRun(run.getId()), recent);
    }

    private record Accepted(String filename, String contentType, EvidenceStore.Staged staged) {
    }

    /** Reads every file to a staging area and checks it; on any failure nothing is kept and nothing is saved. */
    private List<Accepted> stageAll(List<UploadedFile> files, long alreadyAttached) {
        if (files.size() > MAX_FILES_PER_UPLOAD) {
            throw new RuleViolationException("Attach at most " + MAX_FILES_PER_UPLOAD + " files at a time.");
        }
        if (alreadyAttached + files.size() > MAX_FILES_PER_RESULT) {
            throw new RuleViolationException("A result can hold at most " + MAX_FILES_PER_RESULT + " files.");
        }
        List<Accepted> accepted = new ArrayList<>(files.size());
        List<EvidenceStore.Staged> staged = new ArrayList<>(files.size());
        try {
            for (UploadedFile file : files) {
                String name = cleanFilename(file.filename());
                EvidenceStore.Staged s;
                try (InputStream in = file.content().getInputStream()) {
                    s = store.stage(in);
                }
                staged.add(s);
                if (s.size() == 0) {
                    throw new RuleViolationException(name + " is empty.");
                }
                if (s.tooLarge()) {
                    throw new RuleViolationException(name + " is larger than " + Sizes.human(store.maxBytes())
                            + ".");
                }
                String type = EvidenceTypes.detect(s.path()).orElseThrow(() -> new RuleViolationException(
                        name + " is not a file type QAlens accepts. Attach " + EvidenceTypes.ALLOWED_DESCRIPTION
                                + "."));
                accepted.add(new Accepted(name, type, s));
            }
            return accepted;
        } catch (IOException e) {
            staged.forEach(store::discard);
            throw new UncheckedIOException(e);
        } catch (RuntimeException e) {
            staged.forEach(store::discard);
            throw e;
        }
    }

    /** Stores each accepted file once per result; returns {attached, skipped as already attached}. */
    private int[] attachAll(Long resultId, List<Accepted> accepted) {
        Set<String> seen = new HashSet<>();
        int attached = 0;
        int skipped = 0;
        for (Accepted a : accepted) {
            String sha = a.staged().sha256();
            if (!seen.add(sha) || attachments.existsByResultIdAndSha256(resultId, sha)) {
                skipped++;
                continue;
            }
            String path = store.commit(a.staged());
            attachments.save(new ResultAttachment(resultId, a.filename(), a.contentType(), a.staged().size(), path,
                    sha));
            attached++;
        }
        return new int[] {attached, skipped};
    }

    /** The client's file name without any path, control characters or excess length; used for display only. */
    public static String cleanFilename(String raw) {
        String name = raw == null ? "" : raw;
        name = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
        name = name.replaceAll("[\\p{Cntrl}\\p{Zl}\\p{Zp}\"]", "").strip();
        if (name.isEmpty() || name.equals(".") || name.equals("..")) {
            return "evidence";
        }
        return name.codePointCount(0, name.length()) <= 255 ? name
                : name.substring(0, name.offsetByCodePoints(0, 255));
    }

    private Map<Long, List<AttachmentView>> attachmentsOf(Collection<Long> resultIds) {
        if (resultIds.isEmpty()) {
            return Map.of();
        }
        return attachments.findByResultIdInOrderByIdAsc(resultIds).stream().collect(Collectors.groupingBy(
                ResultAttachment::getResultId, Collectors.mapping(a -> new AttachmentView(a.getId(), a.getFilename(),
                        a.getContentType(), a.getSizeBytes()), Collectors.toList())));
    }

    /** The first untested execution after this one in scheduling order, wrapping round; null when none is left. */
    private Long nextUntested(Long runId, Long currentId) {
        List<Long> untested = executions.findUntestedIds(runId).stream().filter(id -> !id.equals(currentId))
                .toList();
        return untested.stream().filter(id -> id > currentId).findFirst()
                .orElse(untested.isEmpty() ? null : untested.get(0));
    }

    private static String name(String displayName) {
        return displayName == null ? "Unknown user" : displayName;
    }

    private TestRun scopedRun(Long projectId, Long runId) {
        return runs.findByIdAndProjectId(runId, projectId).orElseThrow(ResourceNotFoundException::new);
    }

    private TestExecution scopedExecution(TestRun run, Long executionId) {
        return executions.findByIdAndRunId(executionId, run.getId()).orElseThrow(ResourceNotFoundException::new);
    }
}
