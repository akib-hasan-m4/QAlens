package com.qalens.service.run;

import com.qalens.domain.ResultOutcome;
import java.time.OffsetDateTime;
import java.util.List;

/** The run progress view: the run with its tally, per-assignee tallies, totals and the latest results. */
public record RunProgress(RunSummary run, List<AssigneeProgress> byAssignee, long resultCount, long elapsedMs,
                          List<RecentResult> recent) {

    public RunProgress {
        byAssignee = List.copyOf(byAssignee);
        recent = List.copyOf(recent);
    }

    public String elapsed() {
        return elapsedMs == 0 ? "None recorded" : Sizes.duration(elapsedMs);
    }

    /** {@code assigneeId} and {@code name} are null for the unassigned executions. */
    public record AssigneeProgress(Long assigneeId, String name, RunTally tally) {
    }

    public record RecentResult(Long resultId, Long executionId, Long caseId, String title,
                               ResultOutcome outcome, String executedByName,
                               OffsetDateTime executedAt) {
    }
}
