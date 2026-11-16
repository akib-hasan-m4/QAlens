package com.qalens.service.testcase;

import com.qalens.domain.TestStep;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Aligns two step lists for a side-by-side view. Steps that appear unchanged in both lists (longest common
 * subsequence) are {@code SAME}. A removed step followed directly by an added step is shown as one {@code CHANGED}
 * row. Any other unmatched step is {@code REMOVED} (left only) or {@code ADDED} (right only).
 */
public final class StepDiff {

    public enum Kind { SAME, CHANGED, REMOVED, ADDED }

    /** One aligned row. {@code leftNo}/{@code rightNo} are 1-based step numbers, null on the empty side. */
    public record Row(Kind kind, Integer leftNo, TestStep left, Integer rightNo, TestStep right) {

        public boolean actionChanged() {
            return kind == Kind.CHANGED && !Objects.equals(left.action(), right.action());
        }

        public boolean expectedChanged() {
            return kind == Kind.CHANGED && !Objects.equals(left.expected(), right.expected());
        }
    }

    private StepDiff() {
    }

    public static List<Row> of(List<TestStep> left, List<TestStep> right) {
        int n = left.size();
        int m = right.size();
        int[][] lcs = new int[n + 1][m + 1];
        for (int i = n - 1; i >= 0; i--) {
            for (int j = m - 1; j >= 0; j--) {
                lcs[i][j] = left.get(i).equals(right.get(j)) ? lcs[i + 1][j + 1] + 1
                        : Math.max(lcs[i + 1][j], lcs[i][j + 1]);
            }
        }
        List<Row> raw = new ArrayList<>();
        int i = 0;
        int j = 0;
        while (i < n || j < m) {
            if (i < n && j < m && left.get(i).equals(right.get(j))) {
                raw.add(new Row(Kind.SAME, i + 1, left.get(i), j + 1, right.get(j)));
                i++;
                j++;
            } else if (j < m && (i == n || lcs[i][j + 1] >= lcs[i + 1][j])) {
                raw.add(new Row(Kind.ADDED, null, null, j + 1, right.get(j)));
                j++;
            } else {
                raw.add(new Row(Kind.REMOVED, i + 1, left.get(i), null, null));
                i++;
            }
        }
        return pairChanges(raw);
    }

    /** Within each run of unmatched rows, pairs removals with additions in order as CHANGED rows. */
    private static List<Row> pairChanges(List<Row> raw) {
        List<Row> out = new ArrayList<>();
        int k = 0;
        while (k < raw.size()) {
            if (raw.get(k).kind() == Kind.SAME) {
                out.add(raw.get(k++));
                continue;
            }
            List<Row> removed = new ArrayList<>();
            List<Row> added = new ArrayList<>();
            while (k < raw.size() && raw.get(k).kind() != Kind.SAME) {
                (raw.get(k).kind() == Kind.REMOVED ? removed : added).add(raw.get(k));
                k++;
            }
            int paired = Math.min(removed.size(), added.size());
            for (int p = 0; p < paired; p++) {
                Row l = removed.get(p);
                Row r = added.get(p);
                out.add(new Row(Kind.CHANGED, l.leftNo(), l.left(), r.rightNo(), r.right()));
            }
            out.addAll(removed.subList(paired, removed.size()));
            out.addAll(added.subList(paired, added.size()));
        }
        return out;
    }
}
