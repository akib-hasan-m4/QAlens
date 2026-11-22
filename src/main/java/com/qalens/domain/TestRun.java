package com.qalens.domain;

import com.qalens.common.InvalidTransitionException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.Objects;

/** One execution cycle of a project, created from a plan ({@code planId} set) or from an ad-hoc selection. */
@Entity
@Table(name = "test_run")
public class TestRun {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "project_id", nullable = false, updatable = false)
    private Long projectId;

    @Column(name = "plan_id", updatable = false)
    private Long planId;

    @Column(nullable = false, length = 200, updatable = false)
    private String name;

    @Column(name = "build_ref", length = 100, updatable = false)
    private String buildRef;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RunStatus status = RunStatus.OPEN;

    @Column(name = "created_by", nullable = false, updatable = false)
    private Long createdBy;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "closed_at")
    private OffsetDateTime closedAt;

    protected TestRun() {
    }

    public TestRun(Long projectId, Long planId, String name, String buildRef, Long createdBy) {
        this.projectId = Objects.requireNonNull(projectId);
        this.planId = planId;
        this.name = Objects.requireNonNull(name);
        this.buildRef = buildRef;
        this.createdBy = Objects.requireNonNull(createdBy);
    }

    /** Closing is one-way. Closing a run that is already closed is a conflict and changes nothing. */
    public void close(OffsetDateTime at) {
        requireOpen();
        this.status = RunStatus.CLOSED;
        this.closedAt = Objects.requireNonNull(at);
    }

    public void requireOpen() {
        if (!isOpen()) {
            throw new InvalidTransitionException("This run is closed");
        }
    }

    public boolean isOpen() {
        return status == RunStatus.OPEN;
    }

    public Long getId() {
        return id;
    }

    public Long getProjectId() {
        return projectId;
    }

    public Long getPlanId() {
        return planId;
    }

    public String getName() {
        return name;
    }

    public String getBuildRef() {
        return buildRef;
    }

    public RunStatus getStatus() {
        return status;
    }

    public Long getCreatedBy() {
        return createdBy;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getClosedAt() {
        return closedAt;
    }
}
