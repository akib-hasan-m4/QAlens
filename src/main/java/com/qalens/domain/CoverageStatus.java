package com.qalens.domain;

/** Whether a requirement is verified by its linked cases. The first two are coverage gaps. */
public enum CoverageStatus {

    NO_CASES("No cases"),
    NEVER_PASSED("Never passed"),
    /** At least one linked case has passed at some time; its latest result may still be a failure. */
    COVERED("Covered");

    private final String label;

    CoverageStatus(String label) {
        this.label = label;
    }

    public static CoverageStatus of(int linkedCases, int casesEverPassed) {
        if (linkedCases == 0) {
            return NO_CASES;
        }
        return casesEverPassed == 0 ? NEVER_PASSED : COVERED;
    }

    public String label() {
        return label;
    }

    public boolean isGap() {
        return this != COVERED;
    }
}
