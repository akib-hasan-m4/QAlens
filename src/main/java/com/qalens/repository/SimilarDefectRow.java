package com.qalens.repository;

import com.qalens.domain.DefectPriority;
import com.qalens.domain.DefectSeverity;
import com.qalens.domain.DefectStatus;

/** A defect found near a query vector, with the labels triage votes on. {@code similarity} is cosine, -1 to 1. */
public record SimilarDefectRow(Long id, String title, DefectStatus status, DefectSeverity severity,
                               DefectPriority priority, String component, Long duplicateOfId, double similarity) {
}
