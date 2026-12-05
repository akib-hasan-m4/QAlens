package com.qalens.repository;

import com.qalens.domain.ExecutionStatus;

/** Executions of one run per assignee and status; {@code assigneeId} is null for unassigned executions. */
public interface AssigneeStatusCount {

    Long getAssigneeId();

    String getAssigneeName();

    ExecutionStatus getStatus();

    long getTotal();
}
