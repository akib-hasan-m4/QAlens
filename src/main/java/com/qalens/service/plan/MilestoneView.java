package com.qalens.service.plan;

import com.qalens.service.run.RunTally;
import java.time.LocalDate;

/**
 * A milestone with its roll-up: the plans tied to it, the cases they select, and the runs started from those plans
 * with their executions summed by status.
 */
public record MilestoneView(Long id, String name, LocalDate dueDate, boolean completed, boolean overdue,
                            int planCount, long caseCount, int runCount, int openRunCount, RunTally runTally) {
}
