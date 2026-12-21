package com.qalens.ingest;

import com.qalens.domain.ImportDetails;

/** What one run did, as stored on {@code import_run} and printed at the end of a command-line import. */
public record IngestOutcome(long runId, String source, int rowsRead, int created, int skipped, int rejected,
                            long millis, ImportDetails details) {
}
