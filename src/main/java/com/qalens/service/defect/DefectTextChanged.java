package com.qalens.service.defect;

/** Published when a defect is filed or its text may have changed, so it can be embedded after the commit. */
public record DefectTextChanged(Long projectId, Long defectId, String title, String description) {
}
