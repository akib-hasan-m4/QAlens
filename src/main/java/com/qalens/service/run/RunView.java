package com.qalens.service.run;

import java.util.List;

/** The execution board: the run, who created it, its milestone (through its plan) and its executions. */
public record RunView(RunSummary run, String createdByName, Long milestoneId, String milestoneName,
                      List<ExecutionView> executions) {

    public RunView {
        executions = List.copyOf(executions);
    }
}
