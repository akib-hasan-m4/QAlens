package com.qalens.domain;

public enum CasePriority {
    LOW("Low"), MEDIUM("Medium"), HIGH("High");

    private final String label;

    CasePriority(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
