package com.qalens.service.defect;

import com.qalens.domain.DefectPriority;
import com.qalens.domain.DefectSeverity;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Input for filing or editing a defect. {@code resultId} is only used when filing: the new defect is linked to that
 * failing result. Status is never part of this form; it changes only through a transition.
 */
public record DefectForm(
        @NotBlank(message = "Title is required")
        @Size(max = 500, message = "Title must be at most 500 characters")
        @Pattern(regexp = "^[^\\p{Cntrl}]*$", message = "Title must be a single line of text")
        String title,

        @Size(max = 10000, message = "Description must be at most 10000 characters")
        String description,

        @NotNull(message = "Pick a severity")
        DefectSeverity severity,

        @NotNull(message = "Pick a priority")
        DefectPriority priority,

        @Size(max = 100, message = "Component must be at most 100 characters")
        @Pattern(regexp = "^[^\\p{Cntrl}]*$", message = "Component must be a single line of text")
        String component,

        Long assigneeId,

        @Size(max = 100, message = "External reference must be at most 100 characters")
        @Pattern(regexp = "^[^\\p{Cntrl}]*$", message = "External reference must be a single line of text")
        String externalRef,

        Long resultId) {

    public DefectForm {
        title = title == null ? null : title.strip();
        description = description == null || description.isBlank() ? null : description.strip();
        component = component == null || component.isBlank() ? null : component.strip();
        externalRef = externalRef == null || externalRef.isBlank() ? null : externalRef.strip();
    }

    public static DefectForm blank() {
        return new DefectForm(null, null, DefectSeverity.MEDIUM, DefectPriority.MEDIUM, null, null, null, null);
    }
}
