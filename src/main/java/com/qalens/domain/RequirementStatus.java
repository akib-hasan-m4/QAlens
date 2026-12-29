package com.qalens.domain;

public enum RequirementStatus {
    DRAFT("Draft"), APPROVED("Approved"), DEPRECATED("Deprecated");

    private final String label;

    RequirementStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
