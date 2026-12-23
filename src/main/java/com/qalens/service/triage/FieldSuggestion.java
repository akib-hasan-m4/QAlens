package com.qalens.service.triage;

/**
 * A suggested value for one triage field. {@code votes} reads like "High 5 · Medium 3"; {@code note} says how the
 * value was chosen; {@code matchesCurrent} is true when the defect already has this value.
 */
public record FieldSuggestion(String field, String label, String value, String valueLabel, Source source,
                              String votes, int agreeing, int voters, String note, boolean matchesCurrent) {

    public enum Source {
        /** The weighted vote of the nearest past defects. */
        VOTE,
        /** The decision model chose, given the defect and the vote. */
        AI,
        /** AI was switched on but failed or answered badly, so the vote is shown. */
        AI_FALLBACK
    }
}
