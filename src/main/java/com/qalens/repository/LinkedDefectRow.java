package com.qalens.repository;

import com.qalens.domain.DefectStatus;

/** A defect linked to a result, for the execution page. */
public interface LinkedDefectRow {

    Long getResultId();

    Long getDefectId();

    String getTitle();

    DefectStatus getStatus();
}
