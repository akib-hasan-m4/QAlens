package com.qalens.domain;

public enum RequirementPriority {
    LOW("Low"), MEDIUM("Medium"), HIGH("High");

    private final String label;

    RequirementPriority(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
