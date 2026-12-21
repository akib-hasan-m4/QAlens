package com.qalens.ingest;

import com.qalens.domain.DefectPriority;
import com.qalens.domain.DefectSeverity;
import com.qalens.domain.DefectStatus;
import java.time.OffsetDateTime;

/**
 * A defect as a source described it, already mapped to QAlens values. {@code status} is DUPLICATE only when
 * {@code duplicateOfRef} names the original in the same project. {@code sourceLabels} keeps the source's own words
 * (e.g. "Resolved / Fixed") for the history entry, so the mapping can be checked against the original.
 */
public record DefectRecord(String sourceRef, String title, String description, DefectSeverity severity,
                           DefectPriority priority, String component, DefectStatus status, String duplicateOfRef,
                           OffsetDateTime createdAt, String sourceLabels) {
}
