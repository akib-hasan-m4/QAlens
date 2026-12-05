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

/**
 * One recorded attempt at an execution (table {@code result}). Append-only like case versions: recording again adds
 * a row and moves the execution's status, so the history of every attempt is kept. It belongs to an execution, and
 * through it to the case version the run froze (spec rule 2), never to the case as it reads today.
 */
@Entity
@Immutable
@Table(name = "result")
public class TestResult {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "execution_id", nullable = false)
    private Long executionId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private ResultOutcome outcome;

    private String comment;

    @Column(name = "elapsed_ms")
    private Long elapsedMs;

    @Column(name = "executed_by", nullable = false)
    private Long executedBy;

    @Column(name = "executed_at", nullable = false, insertable = false, updatable = false)
    private OffsetDateTime executedAt;

    protected TestResult() {
    }

    public TestResult(Long executionId, ResultOutcome outcome, String comment, Long elapsedMs, Long executedBy) {
        this.executionId = Objects.requireNonNull(executionId);
        this.outcome = Objects.requireNonNull(outcome);
        this.comment = comment;
        this.elapsedMs = elapsedMs;
        this.executedBy = Objects.requireNonNull(executedBy);
    }

    public Long getId() {
        return id;
    }

    public Long getExecutionId() {
        return executionId;
    }

    public ResultOutcome getOutcome() {
        return outcome;
    }

    public String getComment() {
        return comment;
    }

    public Long getElapsedMs() {
        return elapsedMs;
    }

    public Long getExecutedBy() {
        return executedBy;
    }

    public OffsetDateTime getExecutedAt() {
        return executedAt;
    }
}
