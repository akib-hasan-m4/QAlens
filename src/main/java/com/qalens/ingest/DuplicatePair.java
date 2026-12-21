package com.qalens.ingest;

/**
 * A known duplicate pair (ground truth for evaluating duplicate detection). {@code defectRef} is the later report,
 * {@code originalRef} the one it duplicates. TRAIN pairs may be used to calibrate thresholds; TEST pairs only to
 * report results.
 */
public record DuplicatePair(String defectRef, String originalRef, Split split) {

    public enum Split { TRAIN, TEST }
}
