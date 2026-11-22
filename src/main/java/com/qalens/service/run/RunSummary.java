package com.qalens.service.run;

import com.qalens.domain.RunStatus;
import java.time.OffsetDateTime;

/** {@code planName} is null for an ad-hoc run. */
public record RunSummary(Long id, String name, String buildRef, Long planId, String planName, RunStatus status,
                         OffsetDateTime createdAt, OffsetDateTime closedAt, RunTally tally) {

    public boolean open() {
        return status == RunStatus.OPEN;
    }
}
