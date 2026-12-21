package com.qalens.domain;

import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** A defect found by (or blamed for) a failing or blocked result. */
@Entity
@Table(name = "result_defect")
public class ResultDefect {

    @EmbeddedId
    private ResultDefectId id;

    protected ResultDefect() {
    }

    public ResultDefect(Long resultId, Long defectId) {
        this.id = new ResultDefectId(resultId, defectId);
    }

    public ResultDefectId getId() {
        return id;
    }
}
