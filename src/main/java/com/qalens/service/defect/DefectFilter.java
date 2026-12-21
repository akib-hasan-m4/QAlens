package com.qalens.service.defect;

import com.qalens.domain.DefectStatus;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;

/**
 * The defect list filter as it arrives in the URL. {@code status} is "open" (the default), "all" or one status name;
 * anything else falls back to open, so a hand-edited URL cannot inject a query.
 */
public record DefectFilter(String status, String q, boolean mine) {

    public DefectFilter {
        status = status == null || status.isBlank() ? "open" : status;
        q = q == null || q.isBlank() ? null : q.strip();
    }

    public static DefectFilter open() {
        return new DefectFilter(null, null, false);
    }

    Set<DefectStatus> statuses() {
        if (status.equals("all")) {
            return EnumSet.allOf(DefectStatus.class);
        }
        return Arrays.stream(DefectStatus.values()).filter(s -> s.name().equals(status)).findFirst()
                .map(EnumSet::of)
                .orElseGet(() -> EnumSet.copyOf(Arrays.stream(DefectStatus.values()).filter(DefectStatus::isOpen)
                        .toList()));
    }
}
