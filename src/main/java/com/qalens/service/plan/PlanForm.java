package com.qalens.service.plan;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Input for creating and editing a plan. {@code milestoneId} null means the plan is not tied to a milestone. */
public record PlanForm(
        @NotBlank(message = "Name is required")
        @Size(max = 200, message = "Name must be at most 200 characters")
        @Pattern(regexp = "^[^\\p{Cntrl}]*$", message = "Name must be a single line of text")
        String name,

        Long milestoneId) {

    public PlanForm {
        name = name == null ? null : name.strip();
    }

    public static PlanForm blank() {
        return new PlanForm(null, null);
    }
}
