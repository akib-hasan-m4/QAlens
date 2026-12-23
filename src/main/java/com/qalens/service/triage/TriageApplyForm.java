package com.qalens.service.triage;

import com.qalens.domain.DefectPriority;
import com.qalens.domain.DefectSeverity;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** The suggestions a user accepted; a null field is left as it is. */
public record TriageApplyForm(
        DefectSeverity severity,
        DefectPriority priority,
        @Size(max = 100, message = "Component must be at most 100 characters")
        @Pattern(regexp = "^[^\\p{Cntrl}]*$", message = "Component must be a single line of text")
        String component) {

    public TriageApplyForm {
        component = component == null || component.isBlank() ? null : component.strip();
    }

    public boolean isEmpty() {
        return severity == null && priority == null && component == null;
    }
}
