package com.qalens.service.defect;

import com.qalens.domain.DefectPriority;
import com.qalens.domain.DefectSeverity;
import com.qalens.domain.DefectStatus;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Everything the defect page shows. {@code moves} are the transitions the caller may make now; {@code duplicateOf}
 * is set for a duplicate, {@code duplicates} lists the defects marked as duplicates of this one.
 */
public record DefectDetail(Long id, String title, String description, DefectSeverity severity, DefectPriority priority,
                           String component, DefectStatus status, Long assigneeId, String assigneeName,
                           String reporterName, String externalRef, OffsetDateTime createdAt,
                           DefectSummary duplicateOf, List<DefectSummary> duplicates, List<HistoryEntry> history,
                           List<LinkedResult> results, List<DefectStatus> moves, String sourceRef) {

    public DefectDetail {
        duplicates = List.copyOf(duplicates);
        history = List.copyOf(history);
        results = List.copyOf(results);
        moves = List.copyOf(moves);
    }

    public record HistoryEntry(DefectStatus from, DefectStatus to, String comment, String byName,
                               OffsetDateTime at) {
    }
}
