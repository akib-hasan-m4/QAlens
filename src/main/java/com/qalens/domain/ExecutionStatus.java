package com.qalens.domain;

/**
 * Latest state of one execution. Every execution starts {@code UNTESTED}; the other values mirror the result
 * outcomes ({@code result.outcome}); recording a result sets the status to its outcome.
 */
public enum ExecutionStatus {
    UNTESTED,
    PASS,
    FAIL,
    BLOCKED,
    SKIPPED
}
