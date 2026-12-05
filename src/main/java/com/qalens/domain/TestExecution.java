package com.qalens.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.Objects;

/**
 * One case scheduled in a run. {@code caseVersionId} is the snapshot (spec rule 2): it is copied from the case's
 * current version when the run is created and is never updated, so later edits to the case cannot change what
 * this execution ran against.
 */
@Entity
@Table(name = "test_execution")
public class TestExecution {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "run_id", nullable = false, updatable = false)
    private Long runId;

    @Column(name = "case_id", nullable = false, updatable = false)
    private Long caseId;

    @Column(name = "case_version_id", nullable = false, updatable = false)
    private Long caseVersionId;

    @Column(name = "assignee_id")
    private Long assigneeId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ExecutionStatus status = ExecutionStatus.UNTESTED;

    protected TestExecution() {
    }

    public TestExecution(Long runId, Long caseId, Long caseVersionId) {
        this.runId = Objects.requireNonNull(runId);
        this.caseId = Objects.requireNonNull(caseId);
        this.caseVersionId = Objects.requireNonNull(caseVersionId);
    }

    /** A new result moves the status to its outcome; the latest result always wins. */
    public void record(ResultOutcome outcome) {
        this.status = outcome.toStatus();
    }

    /** {@code null} clears the assignee. */
    public void assignTo(Long userId) {
        this.assigneeId = userId;
    }

    public Long getId() {
        return id;
    }

    public Long getRunId() {
        return runId;
    }

    public Long getCaseId() {
        return caseId;
    }

    public Long getCaseVersionId() {
        return caseVersionId;
    }

    public Long getAssigneeId() {
        return assigneeId;
    }

    public ExecutionStatus getStatus() {
        return status;
    }
}
