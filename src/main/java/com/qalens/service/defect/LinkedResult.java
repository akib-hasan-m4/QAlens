package com.qalens.service.defect;

import com.qalens.domain.ResultOutcome;
import java.time.OffsetDateTime;

/** A result a defect is linked to, with where it was recorded. */
public record LinkedResult(Long resultId, ResultOutcome outcome, String comment, OffsetDateTime executedAt, Long runId,
                           String runName, String buildRef, Long executionId, Long caseId, int versionNo,
                           String caseTitle) {
}
