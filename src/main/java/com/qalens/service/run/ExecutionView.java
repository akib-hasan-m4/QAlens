package com.qalens.service.run;

import com.qalens.domain.CasePriority;
import com.qalens.domain.ExecutionStatus;

/**
 * One board row. {@code versionNo} and {@code title} come from the frozen version; {@code currentVersionNo} is the
 * case's version today, so the board can show that the case has moved on since the run began.
 */
public record ExecutionView(Long id, Long caseId, String title, CasePriority priority, int versionNo,
                            int currentVersionNo, ExecutionStatus status, Long assigneeId, String assigneeName) {

    public boolean caseEditedSince() {
        return currentVersionNo != versionNo;
    }
}
