package com.qalens.service.defect;

import com.qalens.domain.DefectStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * A requested status change. {@code from} is the status the page showed: if the defect has moved since, the request
 * is a 409 rather than a silent change on top of someone else's. {@code duplicateOfId} is needed for DUPLICATE only.
 */
public record TransitionForm(
        @NotNull DefectStatus from,
        @NotNull DefectStatus to,
        Long duplicateOfId,
        @Size(max = 4000, message = "Comment must be at most 4000 characters") String comment) {

    public TransitionForm {
        comment = comment == null || comment.isBlank() ? null : comment.strip();
    }
}
