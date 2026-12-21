package com.qalens.ingest.source;

import com.qalens.domain.DefectPriority;
import com.qalens.domain.DefectSeverity;
import com.qalens.domain.DefectStatus;
import java.util.Locale;

/**
 * Maps Bugzilla labels (Eclipse and Mozilla, and any Bugzilla export) onto QAlens values. Bugzilla splits the state
 * into a status (NEW, ASSIGNED, RESOLVED, VERIFIED, CLOSED, REOPENED) and, once resolved, a resolution (FIXED,
 * DUPLICATE, WONTFIX, ...). Only FIXED keeps the RESOLVED/VERIFIED/CLOSED distinction; any other resolution means
 * closed without a fix, which QAlens calls REJECTED.
 */
public final class BugzillaLabels {

    private BugzillaLabels() {
    }

    public static Mapped status(String status, String resolution) {
        String s = norm(status);
        String r = norm(resolution);
        if (r.equals("duplicate")) {
            return new Mapped(DefectStatus.REJECTED, true);
        }
        if (!r.isEmpty() && !r.equals("fixed")) {
            return new Mapped(DefectStatus.REJECTED, false);
        }
        return new Mapped(switch (s) {
            case "assigned" -> DefectStatus.TRIAGED;
            case "reopened" -> DefectStatus.IN_PROGRESS;
            case "resolved" -> DefectStatus.RESOLVED;
            case "verified" -> DefectStatus.VERIFIED;
            case "closed" -> DefectStatus.CLOSED;
            default -> DefectStatus.NEW;
        }, false);
    }

    /** Bugzilla severities; "enhancement" is a feature request, not a fault, so it gets the lowest severity. */
    public static DefectSeverity severity(String severity) {
        return switch (norm(severity)) {
            case "blocker", "critical" -> DefectSeverity.CRITICAL;
            case "major" -> DefectSeverity.HIGH;
            case "minor", "trivial", "enhancement" -> DefectSeverity.LOW;
            default -> DefectSeverity.MEDIUM;
        };
    }

    /** P1 is the most urgent, P5 the least; Mozilla's "--" means not set. */
    public static DefectPriority priority(String priority) {
        return switch (norm(priority)) {
            case "p1" -> DefectPriority.URGENT;
            case "p2" -> DefectPriority.HIGH;
            case "p4", "p5" -> DefectPriority.LOW;
            default -> DefectPriority.MEDIUM;
        };
    }

    static String norm(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
