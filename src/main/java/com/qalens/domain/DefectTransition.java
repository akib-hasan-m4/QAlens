package com.qalens.domain;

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
import org.hibernate.annotations.Immutable;

/** One status change of a defect: who moved it, from what, to what, when and why. Append-only. */
@Entity
@Immutable
@Table(name = "defect_transition")
public class DefectTransition {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "defect_id", nullable = false)
    private Long defectId;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", nullable = false, length = 20)
    private DefectStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, length = 20)
    private DefectStatus toStatus;

    private String comment;

    @Column(name = "changed_by", nullable = false)
    private Long changedBy;

    @Column(name = "changed_at", nullable = false, insertable = false, updatable = false)
    private OffsetDateTime changedAt;

    protected DefectTransition() {
    }

    public DefectTransition(Long defectId, DefectStatus fromStatus, DefectStatus toStatus, String comment,
                            Long changedBy) {
        this.defectId = Objects.requireNonNull(defectId);
        this.fromStatus = Objects.requireNonNull(fromStatus);
        this.toStatus = Objects.requireNonNull(toStatus);
        this.comment = comment;
        this.changedBy = Objects.requireNonNull(changedBy);
    }

    public Long getId() {
        return id;
    }

    public Long getDefectId() {
        return defectId;
    }

    public DefectStatus getFromStatus() {
        return fromStatus;
    }

    public DefectStatus getToStatus() {
        return toStatus;
    }

    public String getComment() {
        return comment;
    }

    public Long getChangedBy() {
        return changedBy;
    }

    public OffsetDateTime getChangedAt() {
        return changedAt;
    }
}
