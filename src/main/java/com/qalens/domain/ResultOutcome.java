package com.qalens.domain;

/** What a tester recorded for one attempt at an execution; matches the {@code result.outcome} check constraint. */
public enum ResultOutcome {
    PASS,
    FAIL,
    BLOCKED,
    SKIPPED;

    /** The execution status a result with this outcome leaves behind. */
    public ExecutionStatus toStatus() {
        return ExecutionStatus.valueOf(name());
    }
}
