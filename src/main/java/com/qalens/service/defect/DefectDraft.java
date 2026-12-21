package com.qalens.service.defect;

/** A new-defect form prefilled from a failing result, and that result. */
public record DefectDraft(DefectForm form, LinkedResult source) {
}
