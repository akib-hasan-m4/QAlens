package com.qalens.ai;

import com.qalens.repository.SimilarDefectRow;
import java.util.List;

/** The defects nearest a text, or why there are none: {@code ok} is false when the embedding model failed. */
public record DefectSearch(boolean ok, String message, List<SimilarDefectRow> rows, String model, long latencyMs) {

    public DefectSearch {
        rows = List.copyOf(rows);
    }

    static DefectSearch unavailable(String message, long latencyMs) {
        return new DefectSearch(false, message, List.of(), null, latencyMs);
    }
}
