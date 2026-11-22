package com.qalens.repository;

import com.qalens.domain.CasePriority;
import com.qalens.domain.ExecutionStatus;

/**
 * One execution joined to the version it was frozen at (never the case's current version) and its assignee;
 * shaped by the aliases in {@link TestExecutionRepository}.
 */
public interface ExecutionRow {

    Long getExecutionId();

    Long getCaseId();

    Long getCaseVersionId();

    int getVersionNo();

    String getTitle();

    CasePriority getPriority();

    ExecutionStatus getStatus();

    Long getAssigneeId();

    String getAssigneeName();
}
