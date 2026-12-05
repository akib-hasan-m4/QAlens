package com.qalens.service.run;

import com.qalens.domain.ResultOutcome;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Input for recording a result. Time spent is optional and entered in whole minutes. */
public record ResultForm(
        @NotNull(message = "Pick an outcome")
        ResultOutcome outcome,

        @Size(max = 4000, message = "Comment must be at most 4000 characters")
        String comment,

        @Min(value = 0, message = "Time spent cannot be negative")
        @Max(value = 1440, message = "Time spent must be at most 1440 minutes (one day)")
        Integer elapsedMinutes) {

    public ResultForm {
        comment = comment == null || comment.isBlank() ? null : comment.strip();
    }

    public static ResultForm blank() {
        return new ResultForm(null, null, null);
    }

    Long elapsedMs() {
        return elapsedMinutes == null ? null : elapsedMinutes * 60_000L;
    }
}
