package com.qalens.domain;

/** The defect lifecycle (spec rule 3). Which moves are legal, and for whom, is in {@link DefectWorkflow}. */
public enum DefectStatus {
    NEW,
    TRIAGED,
    IN_PROGRESS,
    RESOLVED,
    VERIFIED,
    CLOSED,
    REJECTED,
    DUPLICATE;

    /** Still needs work or a decision; closed, rejected and duplicate defects are done. */
    public boolean isOpen() {
        return this != CLOSED && this != REJECTED && this != DUPLICATE;
    }

    public String label() {
        return switch (this) {
            case NEW -> "New";
            case TRIAGED -> "Triaged";
            case IN_PROGRESS -> "In progress";
            case RESOLVED -> "Resolved";
            case VERIFIED -> "Verified";
            case CLOSED -> "Closed";
            case REJECTED -> "Rejected";
            case DUPLICATE -> "Duplicate";
        };
    }
}
