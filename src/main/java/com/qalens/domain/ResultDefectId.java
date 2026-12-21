package com.qalens.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;

@Embeddable
public record ResultDefectId(
        @Column(name = "result_id") Long resultId,
        @Column(name = "defect_id") Long defectId) implements Serializable {
}
