package com.qalens.service.requirement;

import com.qalens.common.LikeEscaper;
import com.qalens.repository.CoverageRow;
import com.qalens.repository.TraceabilityStore;
import com.qalens.repository.TracedCaseRow;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The traceability matrix: requirements against their linked cases and latest results. Read-only, no AI. */
@Service
public class TraceabilityService {

    static final int PAGE_SIZE = 50;

    private final TraceabilityStore store;

    public TraceabilityService(TraceabilityStore store) {
        this.store = store;
    }

    /** A page past the end shows the last page. */
    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER', 'DEVELOPER', 'VIEWER')")
    @Transactional(readOnly = true)
    public TraceabilityView matrix(Long projectId, TraceabilityFilter filter) {
        String pattern = LikeEscaper.contains(filter.q());
        int matches = store.count(projectId, filter.deprecated(), filter.shown(), pattern);
        int pages = Math.max(1, (matches + PAGE_SIZE - 1) / PAGE_SIZE);
        int page = Math.min(filter.page(), pages);
        List<CoverageRow> found = store.page(projectId, filter.deprecated(), filter.shown(), pattern, PAGE_SIZE,
                (page - 1) * PAGE_SIZE);
        Map<Long, List<TracedCaseRow>> cases = store
                .cases(projectId, found.stream().map(CoverageRow::id).toList()).stream()
                .collect(Collectors.groupingBy(TracedCaseRow::requirementId));
        return new TraceabilityView(store.totals(projectId, filter.deprecated()), matches, page, pages,
                found.stream().map(r -> new TraceabilityView.Row(r, cases.getOrDefault(r.id(), List.of()))).toList());
    }
}
