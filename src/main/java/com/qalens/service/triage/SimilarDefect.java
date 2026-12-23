package com.qalens.service.triage;

import com.qalens.domain.DefectPriority;
import com.qalens.domain.DefectSeverity;
import com.qalens.domain.DefectStatus;

/** A nearby defect as the panels show it; {@code similarity} is a percentage. */
public record SimilarDefect(Long id, String title, DefectStatus status, int similarity, DefectSeverity severity,
                            DefectPriority priority, String component, Long duplicateOfId) {
}
