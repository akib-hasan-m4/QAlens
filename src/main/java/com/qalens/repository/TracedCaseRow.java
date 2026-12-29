package com.qalens.repository;

import com.qalens.domain.ExecutionStatus;
import java.time.OffsetDateTime;

/** A case linked to a requirement with its latest result; the last five fields are null when it has none. */
public record TracedCaseRow(long requirementId, long caseId, String title, int currentVersion, ExecutionStatus latest,
                            Integer testedVersion, Long executionId, Long runId, String runName,
                            OffsetDateTime executedAt) {

    /** The case was edited after the version its latest result was recorded on. */
    public boolean outdated() {
        return testedVersion != null && testedVersion != currentVersion;
    }
}
