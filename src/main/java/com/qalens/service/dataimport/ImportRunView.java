package com.qalens.service.dataimport;

import com.qalens.domain.ImportDetails;
import java.time.OffsetDateTime;

/** One row of the import history, with its reconciliation report ({@code details} is null for a failed run). */
public record ImportRunView(Long id, String source, String sourceLabel, String location, String startedByName,
                            String status, int rowsRead, int created, int skipped, int rejected,
                            ImportDetails details, String error, OffsetDateTime startedAt, Long seconds) {
}
