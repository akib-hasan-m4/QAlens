package com.qalens.service.requirement;

import com.qalens.repository.CoverageRow;
import com.qalens.repository.CoverageTotals;
import com.qalens.repository.TracedCaseRow;
import java.util.List;

/** One page of the matrix. {@code totals} covers the project; {@code matches} counts what the filter lets through. */
public record TraceabilityView(CoverageTotals totals, int matches, int page, int pages, List<Row> rows) {

    public record Row(CoverageRow requirement, List<TracedCaseRow> cases) {
    }
}
