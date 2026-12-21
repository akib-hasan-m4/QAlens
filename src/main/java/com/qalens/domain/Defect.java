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

/**
 * A reported fault in a project. Its status changes only through {@link #moveTo}, which the service calls after
 * checking {@link DefectWorkflow}; editing the other fields never touches the status.
 */
@Entity
@Table(name = "defect")
public class Defect {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "project_id", nullable = false, updatable = false)
    private Long projectId;

    @Column(nullable = false, length = 500)
    private String title;

    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private DefectSeverity severity;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private DefectPriority priority;

    @Column(length = 100)
    private String component;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DefectStatus status = DefectStatus.NEW;

    @Column(name = "duplicate_of_id")
    private Long duplicateOfId;

    @Column(name = "reporter_id", nullable = false, updatable = false)
    private Long reporterId;

    @Column(name = "assignee_id")
    private Long assigneeId;

    @Column(name = "external_ref", length = 100)
    private String externalRef;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "source_ref", insertable = false, updatable = false)
    private String sourceRef;

    protected Defect() {
    }

    public Defect(Long projectId, Long reporterId) {
        this.projectId = Objects.requireNonNull(projectId);
        this.reporterId = Objects.requireNonNull(reporterId);
    }

    /** Everything a reporter or triager may change; status and duplicate link are not among them. */
    public void edit(String title, String description, DefectSeverity severity, DefectPriority priority,
                     String component, Long assigneeId, String externalRef) {
        this.title = Objects.requireNonNull(title);
        this.description = description;
        this.severity = Objects.requireNonNull(severity);
        this.priority = Objects.requireNonNull(priority);
        this.component = component;
        this.assigneeId = assigneeId;
        this.externalRef = externalRef;
    }

    /**
     * Applies a transition already checked against the workflow. {@code duplicateOfId} is required for DUPLICATE
     * (also a database check) and ignored otherwise.
     */
    public void moveTo(DefectStatus to, Long duplicateOfId) {
        if (DefectWorkflow.find(status, to).isEmpty()) {
            throw new InvalidTransitionException("A defect cannot move from " + status.label() + " to "
                    + to.label() + ".");
        }
        if (to == DefectStatus.DUPLICATE) {
            this.duplicateOfId = Objects.requireNonNull(duplicateOfId);
        }
        this.status = to;
    }

    public Long getId() {
        return id;
    }

    public Long getProjectId() {
        return projectId;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }

    public DefectSeverity getSeverity() {
        return severity;
    }

    public DefectPriority getPriority() {
        return priority;
    }

    public String getComponent() {
        return component;
    }

    public DefectStatus getStatus() {
        return status;
    }

    public Long getDuplicateOfId() {
        return duplicateOfId;
    }

    public Long getReporterId() {
        return reporterId;
    }

    public Long getAssigneeId() {
        return assigneeId;
    }

    public String getExternalRef() {
        return externalRef;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    /** Where an imported row came from, e.g. {@code gitbugs:spark:13512345}; null for rows made in QAlens. */
    public String getSourceRef() {
        return sourceRef;
    }
}
