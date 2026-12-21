package com.qalens.domain;

import java.util.List;
import java.util.Map;

/**
 * The reconciliation part of an import report, stored as JSON on {@code import_run.details}: per-project counts, how
 * source labels were mapped, which rows were rejected or flagged and why, and the reader's notes.
 */
public record ImportDetails(List<ProjectResult> projects, Map<String, Integer> mappings,
                            Map<String, Integer> rejected, Map<String, Integer> warnings, List<String> notes) {

    /**
     * {@code read} counts the records the reader produced for the project; {@code created} plus {@code skipped}
     * (already imported by an earlier run) equals it. {@code pairsRead} counts distinct evaluation pairs;
     * {@code pairsCreated} those stored (both members present in the project).
     */
    public record ProjectResult(Long projectId, String key, String name, boolean projectCreated,
                                int defectsRead, int defectsCreated, int defectsSkipped,
                                int requirementsRead, int requirementsCreated, int requirementsSkipped,
                                int duplicatesLinked, int pairsRead, int pairsCreated) {
    }
}
