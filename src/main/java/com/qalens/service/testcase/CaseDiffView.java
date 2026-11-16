package com.qalens.service.testcase;

import java.util.List;
import java.util.Objects;

/** Two versions of one case side by side. {@code from} and {@code to} are in the order the user asked for. */
public record CaseDiffView(Long caseId, Long suiteId, String suiteName, int currentVersionNo,
                           CaseVersionView from, CaseVersionView to, List<StepDiff.Row> steps,
                           List<CaseVersionView> history) {

    public boolean titleChanged() {
        return !Objects.equals(from.title(), to.title());
    }

    public boolean preconditionChanged() {
        return !Objects.equals(blankToNull(from.precondition()), blankToNull(to.precondition()));
    }

    public boolean priorityChanged() {
        return from.priority() != to.priority();
    }

    public boolean originChanged() {
        return from.origin() != to.origin();
    }

    public boolean stepsChanged() {
        return steps.stream().anyMatch(r -> r.kind() != StepDiff.Kind.SAME);
    }

    public boolean identical() {
        return !titleChanged() && !preconditionChanged() && !priorityChanged() && !originChanged() && !stepsChanged();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
