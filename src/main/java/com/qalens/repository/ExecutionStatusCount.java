package com.qalens.repository;

import com.qalens.domain.ExecutionStatus;

/** Executions of one run in one status; shaped by the aliases in {@link TestExecutionRepository}. */
public interface ExecutionStatusCount {

    Long getRunId();

    ExecutionStatus getStatus();

    Long getTotal();
}
