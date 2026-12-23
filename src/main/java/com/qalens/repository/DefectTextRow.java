package com.qalens.repository;

/** The text of a defect that still needs an embedding. */
public record DefectTextRow(Long id, Long projectId, String title, String description) {
}
