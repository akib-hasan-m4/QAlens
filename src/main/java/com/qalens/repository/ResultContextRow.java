package com.qalens.repository;

import com.qalens.domain.ResultOutcome;
import java.time.OffsetDateTime;

/** A result with the run, execution and frozen case version it belongs to. */
public interface ResultContextRow {

    Long getResultId();

    ResultOutcome getOutcome();

    String getComment();

    OffsetDateTime getExecutedAt();

    Long getRunId();

    String getRunName();

    String getBuildRef();

    Long getExecutionId();

    Long getCaseId();

    Long getCaseVersionId();

    int getVersionNo();

    String getCaseTitle();
}
