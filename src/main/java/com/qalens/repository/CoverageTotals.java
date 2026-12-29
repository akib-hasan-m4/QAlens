package com.qalens.repository;

/** Requirement counts of one project. {@code failing} overlaps the others: a covered requirement can be failing. */
public record CoverageTotals(int total, int covered, int failing) {

    public int gaps() {
        return total - covered;
    }

    /** Rounded down, so 100 means every requirement is covered. */
    public int percent() {
        return total == 0 ? 0 : (int) (covered * 100L / total);
    }
}
