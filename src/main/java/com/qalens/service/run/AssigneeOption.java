package com.qalens.service.run;

/** A project member who may record results, and so may be assigned an execution. */
public record AssigneeOption(Long userId, String displayName) {
}
