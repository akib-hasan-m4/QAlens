package com.qalens.repository;

import com.qalens.domain.ResultOutcome;
import java.time.OffsetDateTime;

/** One result with its case title (from the frozen version) and who recorded it; see {@link TestResultRepository}. */
public interface ResultRow {

    Long getResultId();

    Long getExecutionId();

    Long getCaseId();

    String getTitle();

    ResultOutcome getOutcome();

    String getComment();

    Long getElapsedMs();

    String getExecutedByName();

    OffsetDateTime getExecutedAt();
}
