package com.qalens.domain;

/** Where a version came from; M4 writes AI_GENERATED when a reviewer accepts a draft. */
public enum CaseOrigin {
    MANUAL("Manual"), AI_GENERATED("AI-generated");

    private final String label;

    CaseOrigin(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
