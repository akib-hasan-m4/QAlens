package com.qalens.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;

@Embeddable
public record PlanCaseId(
        @Column(name = "plan_id") Long planId,
        @Column(name = "case_id") Long caseId) implements Serializable {
}
