package com.qalens.domain;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** One case selected into a plan. Holds the case, not a version; runs freeze the version (spec rule 2). */
@Entity
@Table(name = "test_plan_case")
public class PlanCase {

    @EmbeddedId
    private PlanCaseId id;

    @Column(nullable = false)
    private int position;

    protected PlanCase() {
    }

    public PlanCase(Long planId, Long caseId, int position) {
        this.id = new PlanCaseId(planId, caseId);
        this.position = position;
    }

    public PlanCaseId getId() {
        return id;
    }

    public Long getCaseId() {
        return id.caseId();
    }

    public int getPosition() {
        return position;
    }
}
