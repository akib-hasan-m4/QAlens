package com.qalens.domain;

/**
 * Latest state of one execution. Every execution starts {@code UNTESTED}; the other values mirror the result
 * outcomes ({@code result.outcome}) that recording a result (M8) will set.
 */
public enum ExecutionStatus {
    UNTESTED,
    PASS,
    FAIL,
    BLOCKED,
    SKIPPED
}
