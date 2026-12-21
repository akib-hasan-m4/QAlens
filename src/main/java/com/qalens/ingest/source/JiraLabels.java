package com.qalens.ingest.source;

import com.qalens.domain.DefectPriority;
import com.qalens.domain.DefectStatus;
import java.util.Locale;
import java.util.Set;

/**
 * Maps Jira-style labels (as in GitBugs: Apache Cassandra, Hadoop, HBase, Spark) onto QAlens values. A resolution
 * decides the outcome; without one the workflow status decides how far the work got. Unknown values fall back to
 * NEW / MEDIUM and show up in the import report's mapping table, so nothing is mapped silently.
 */
public final class JiraLabels {

    /** Closed without a fix. */
    private static final Set<String> NOT_FIXED = Set.of("invalid", "not a problem", "won't fix", "cannot reproduce",
            "not a bug", "auto closed", "won't do", "incomplete", "abandoned", "works for me", "later", "unresolved");
    /** Closed with a fix. */
    private static final Set<String> FIXED = Set.of("fixed", "done", "implemented", "resolved", "delivered");
    /** Open, and someone is working on it or reviewing a change. */
    private static final Set<String> WORKING = Set.of("in progress", "patch available", "review in progress",
            "changes suggested", "needs committer", "ready to commit", "reopened");

    private JiraLabels() {
    }

    public static Mapped status(String status, String resolution) {
        String s = norm(status);
        String r = norm(resolution);
        if (r.equals("duplicate")) {
            return new Mapped(DefectStatus.REJECTED, true);
        }
        if (NOT_FIXED.contains(r)) {
            return new Mapped(DefectStatus.REJECTED, false);
        }
        if (FIXED.contains(r)) {
            return new Mapped(s.equals("closed") ? DefectStatus.CLOSED : DefectStatus.RESOLVED, false);
        }
        if (WORKING.contains(s)) {
            return new Mapped(DefectStatus.IN_PROGRESS, false);
        }
        if (s.equals("awaiting feedback")) {
            return new Mapped(DefectStatus.TRIAGED, false);
        }
        if (s.equals("resolved")) {
            return new Mapped(DefectStatus.RESOLVED, false);
        }
        if (s.equals("closed")) {
            return new Mapped(DefectStatus.CLOSED, false);
        }
        return new Mapped(DefectStatus.NEW, false);
    }

    /** Jira's default ("Major", or "Normal" in Cassandra) is our MEDIUM; Blocker and Urgent are URGENT. */
    public static DefectPriority priority(String priority) {
        return switch (norm(priority)) {
            case "blocker", "urgent", "highest" -> DefectPriority.URGENT;
            case "critical", "high" -> DefectPriority.HIGH;
            case "minor", "low", "trivial", "lowest" -> DefectPriority.LOW;
            default -> DefectPriority.MEDIUM;
        };
    }

    static String norm(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
