package com.qalens.ingest.source;

import com.qalens.domain.DefectStatus;

/**
 * A source status mapped to QAlens. {@code duplicate} means the source closed it as a duplicate: the reader turns
 * that into DUPLICATE when it knows the original, and into {@code status} (REJECTED) when it does not.
 */
public record Mapped(DefectStatus status, boolean duplicate) {
}
