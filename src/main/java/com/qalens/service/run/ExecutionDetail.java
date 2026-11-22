package com.qalens.service.run;

import com.qalens.domain.TestStep;
import java.util.List;

/** One execution with the full content of the version it was frozen at. */
public record ExecutionDetail(RunSummary run, ExecutionView execution, String precondition, List<TestStep> steps) {

    public ExecutionDetail {
        steps = steps == null ? List.of() : List.copyOf(steps);
    }
}
