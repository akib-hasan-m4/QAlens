package com.qalens.service.plan;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;

/** Input for creating and editing a milestone. An unticked "completed" box arrives as null and means false. */
public record MilestoneForm(
        @NotBlank(message = "Name is required")
        @Size(max = 200, message = "Name must be at most 200 characters")
        @Pattern(regexp = "^[^\\p{Cntrl}]*$", message = "Name must be a single line of text")
        String name,

        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dueDate,

        Boolean completed) {

    public MilestoneForm {
        name = name == null ? null : name.strip();
        completed = Boolean.TRUE.equals(completed);
    }

    public static MilestoneForm blank() {
        return new MilestoneForm(null, null, false);
    }
}
