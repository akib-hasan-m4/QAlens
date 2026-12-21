package com.qalens.service.defect;

import com.qalens.domain.DefectPriority;
import com.qalens.domain.DefectSeverity;
import com.qalens.domain.DefectStatus;
import java.time.OffsetDateTime;

/** One line of the defect list. */
public record DefectSummary(Long id, String title, DefectSeverity severity, DefectPriority priority, String component,
                            DefectStatus status, String assigneeName, String reporterName, OffsetDateTime createdAt) {
}
