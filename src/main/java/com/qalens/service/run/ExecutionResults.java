package com.qalens.service.run;

import java.util.List;

/** Result history of one execution, newest first, and the next untested execution of the run (null if none). */
public record ExecutionResults(List<ResultView> results, Long nextUntestedId) {

    public ExecutionResults {
        results = List.copyOf(results);
    }
}
