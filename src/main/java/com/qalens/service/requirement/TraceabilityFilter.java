package com.qalens.service.requirement;

import com.qalens.repository.TraceabilityStore.Show;

/** The matrix filter as it arrives in the URL. {@code show} is "all" (the default), "gaps" or "failing". */
public record TraceabilityFilter(String show, String q, boolean deprecated, int page) {

    public TraceabilityFilter {
        show = "gaps".equals(show) || "failing".equals(show) ? show : "all";
        q = q == null ? "" : q.strip();
        page = Math.max(1, page);
    }

    Show shown() {
        return Show.valueOf(show.toUpperCase());
    }
}
