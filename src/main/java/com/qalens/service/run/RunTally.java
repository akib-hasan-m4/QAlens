package com.qalens.service.run;

import com.qalens.domain.ExecutionStatus;
import java.util.EnumMap;
import java.util.Map;

/** Executions per status for one run, or summed over several runs. */
public record RunTally(long untested, long pass, long fail, long blocked, long skipped) {

    public static final RunTally EMPTY = new RunTally(0, 0, 0, 0, 0);

    public static RunTally of(Map<ExecutionStatus, Long> counts) {
        Map<ExecutionStatus, Long> c = new EnumMap<>(ExecutionStatus.class);
        c.putAll(counts);
        return new RunTally(c.getOrDefault(ExecutionStatus.UNTESTED, 0L), c.getOrDefault(ExecutionStatus.PASS, 0L),
                c.getOrDefault(ExecutionStatus.FAIL, 0L), c.getOrDefault(ExecutionStatus.BLOCKED, 0L),
                c.getOrDefault(ExecutionStatus.SKIPPED, 0L));
    }

    public RunTally plus(RunTally other) {
        return new RunTally(untested + other.untested, pass + other.pass, fail + other.fail,
                blocked + other.blocked, skipped + other.skipped);
    }

    public long total() {
        return untested + pass + fail + blocked + skipped;
    }

    public long tested() {
        return total() - untested;
    }
}
