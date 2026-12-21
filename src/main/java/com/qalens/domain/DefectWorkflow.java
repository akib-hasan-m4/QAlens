package com.qalens.domain;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The legal defect transitions and who may make each one (spec rule 3). Anything not listed is illegal. The split is
 * deliberate: a developer may resolve and reject but not verify; a tester may verify and reopen but not reject, so
 * neither the reporter nor the fixer can close the loop alone. DUPLICATE and REJECTED are final; CLOSED can only be
 * reopened by an admin or QA lead.
 */
public final class DefectWorkflow {

    public record Transition(DefectStatus from, DefectStatus to, Set<String> roles) {
    }

    private static final Set<String> LEADS = Set.of("ADMIN", "QA_LEAD");
    private static final Set<String> LEADS_TESTER = Set.of("ADMIN", "QA_LEAD", "TESTER");
    private static final Set<String> LEADS_DEVELOPER = Set.of("ADMIN", "QA_LEAD", "DEVELOPER");

    public static final List<Transition> TRANSITIONS = List.of(
            new Transition(DefectStatus.NEW, DefectStatus.TRIAGED, LEADS),
            new Transition(DefectStatus.NEW, DefectStatus.DUPLICATE, LEADS_TESTER),
            new Transition(DefectStatus.TRIAGED, DefectStatus.IN_PROGRESS, LEADS_DEVELOPER),
            new Transition(DefectStatus.TRIAGED, DefectStatus.REJECTED, LEADS_DEVELOPER),
            new Transition(DefectStatus.TRIAGED, DefectStatus.DUPLICATE, LEADS_TESTER),
            new Transition(DefectStatus.IN_PROGRESS, DefectStatus.RESOLVED, LEADS_DEVELOPER),
            new Transition(DefectStatus.RESOLVED, DefectStatus.VERIFIED, LEADS_TESTER),
            new Transition(DefectStatus.RESOLVED, DefectStatus.IN_PROGRESS, LEADS_TESTER),
            new Transition(DefectStatus.VERIFIED, DefectStatus.CLOSED, LEADS),
            new Transition(DefectStatus.CLOSED, DefectStatus.IN_PROGRESS, LEADS));

    private DefectWorkflow() {
    }

    public static Optional<Transition> find(DefectStatus from, DefectStatus to) {
        return TRANSITIONS.stream().filter(t -> t.from() == from && t.to() == to).findFirst();
    }

    /** The moves a member with this project role may make from {@code from}, in table order. */
    public static List<DefectStatus> targetsFor(DefectStatus from, String role) {
        return TRANSITIONS.stream().filter(t -> t.from() == from && t.roles().contains(role))
                .map(Transition::to).toList();
    }
}
