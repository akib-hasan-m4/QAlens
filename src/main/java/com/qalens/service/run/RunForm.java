package com.qalens.service.run;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Objects;

/**
 * Input for creating a run. Exactly one source is used: {@code planId} (the plan's cases) or {@code caseIds}
 * (an ad-hoc selection); the service rejects both or neither.
 */
public record RunForm(
        @NotBlank(message = "Name is required")
        @Size(max = 200, message = "Name must be at most 200 characters")
        @Pattern(regexp = "^[^\\p{Cntrl}]*$", message = "Name must be a single line of text")
        String name,

        @Size(max = 100, message = "Build must be at most 100 characters")
        @Pattern(regexp = "^[^\\p{Cntrl}]*$", message = "Build must be a single line of text")
        String buildRef,

        Long planId,

        List<Long> caseIds) {

    public RunForm {
        name = name == null ? null : name.strip();
        buildRef = buildRef == null || buildRef.isBlank() ? null : buildRef.strip();
        caseIds = caseIds == null ? List.of() : caseIds.stream().filter(Objects::nonNull).toList();
    }

    public static RunForm blank() {
        return new RunForm(null, null, null, List.of());
    }

    public static RunForm fromPlan(Long planId) {
        return new RunForm(null, null, planId, List.of());
    }
}
