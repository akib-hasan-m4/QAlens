package com.qalens.ai.eval;

import java.util.List;
import java.util.Map;

/** Renders the evaluation report map as the markdown summary saved next to the JSON. */
final class Markdown {

    private Markdown() {
    }

    @SuppressWarnings("unchecked")
    static String render(Map<String, Object> r) {
        StringBuilder md = new StringBuilder();
        md.append("# M11 evaluation, ").append(r.get("date")).append("\n\n");
        md.append("Embedding model `").append(r.get("embeddingModel")).append("`, ")
                .append(r.get("embeddedDefects")).append(" defects embedded.\n\n");

        Map<String, Object> d = (Map<String, Object>) r.get("duplicates");
        md.append("## Duplicate detection\n\n").append(d.get("dataset")).append(". ")
                .append(d.get("testQueries")).append(" TEST queries, ").append(d.get("trainQueries"))
                .append(" TRAIN queries. Candidates: every other defect of the same project.\n\n");
        md.append("| Recall@1 | Recall@5 | Recall@10 | MRR@10 |\n|---:|---:|---:|---:|\n| ")
                .append(d.get("recallAt1")).append(" | ").append(d.get("recallAt5")).append(" | ")
                .append(d.get("recallAt10")).append(" | ").append(d.get("mrrAt10")).append(" |\n\n");
        Map<String, Object> tr = (Map<String, Object>) d.get("thresholdTrain");
        Map<String, Object> te = (Map<String, Object>) d.get("thresholdTest");
        md.append("Display threshold chosen on TRAIN (best F1 over the top-5 shown): **")
                .append(d.get("threshold")).append("**\n\n")
                .append("| Split | Precision | Recall | F1 |\n|---|---:|---:|---:|\n")
                .append("| TRAIN | ").append(tr.get("precision")).append(" | ").append(tr.get("recall")).append(" | ")
                .append(tr.get("f1")).append(" |\n")
                .append("| TEST | ").append(te.get("precision")).append(" | ").append(te.get("recall")).append(" | ")
                .append(te.get("f1")).append(" |\n\n")
                .append("Similarity of true TEST pairs: ").append(stats((Map<String, Object>) d.get("similarityOfTruePairs")))
                .append("\n\n");

        Map<String, Object> t = (Map<String, Object>) r.get("triage");
        md.append("## Triage\n\n")
                .append("| Field | Dataset | Queries | Baseline acc. | Baseline macro-F1 | Vote acc. | Vote macro-F1 |\n")
                .append("|---|---|---:|---:|---:|---:|---:|\n");
        for (var e : t.entrySet()) {
            Map<String, Object> f = (Map<String, Object>) e.getValue();
            Map<String, Object> b = (Map<String, Object>) f.get("baseline");
            Map<String, Object> v = (Map<String, Object>) f.get("vote");
            md.append("| ").append(e.getKey()).append(" | ").append(f.get("dataset")).append(" | ")
                    .append(f.get("queries")).append(" | ").append(b.get("accuracy")).append(" | ")
                    .append(b.get("macroF1")).append(" | ").append(v.get("accuracy")).append(" | ")
                    .append(v.get("macroF1")).append(" |\n");
        }
        md.append("\n### Decision model (AI triage) against the vote, on the same defects\n\n")
                .append("| Field | Queries | Vote acc. | Vote macro-F1 | AI acc. | AI macro-F1 | Failures | Latency |\n")
                .append("|---|---:|---:|---:|---:|---:|---:|---|\n");
        for (var e : t.entrySet()) {
            Map<String, Object> f = (Map<String, Object>) e.getValue();
            Map<String, Object> a = (Map<String, Object>) f.get("decisionModel");
            if (a == null) {
                continue;
            }
            Map<String, Object> v = (Map<String, Object>) a.get("voteOnSameQueries");
            Map<String, Object> ai = (Map<String, Object>) a.get("ai");
            md.append("| ").append(e.getKey()).append(" | ").append(a.get("queries")).append(" | ")
                    .append(v.get("accuracy")).append(" | ").append(v.get("macroF1")).append(" | ")
                    .append(ai.get("accuracy")).append(" | ").append(ai.get("macroF1")).append(" | ")
                    .append(a.get("failures")).append(" | ")
                    .append(stats((Map<String, Object>) a.get("latencyMs"))).append(" ms |\n");
        }
        for (var e : t.entrySet()) {
            Map<String, Object> f = (Map<String, Object>) e.getValue();
            confusion(md, e.getKey() + ", neighbour vote", (Map<String, Object>) f.get("vote"));
            Map<String, Object> a = (Map<String, Object>) f.get("decisionModel");
            if (a != null) {
                confusion(md, e.getKey() + ", decision model", (Map<String, Object>) a.get("ai"));
            }
        }
        Map<String, Object> lat = (Map<String, Object>) r.get("latency");
        md.append("\n## Latency\n\nDuplicate search (embed the text, then search the project): ")
                .append(stats((Map<String, Object>) lat.get("duplicateSearchMs"))).append(" ms\n");
        return md.toString();
    }

    @SuppressWarnings("unchecked")
    private static void confusion(StringBuilder md, String title, Map<String, Object> s) {
        if (s == null || !s.containsKey("confusion")) {
            return;
        }
        List<String> labels = (List<String>) s.get("labels");
        int[][] m = (int[][]) s.get("confusion");
        md.append("\n#### Confusion: ").append(title).append(" (rows actual, columns predicted)\n\n| |");
        labels.forEach(l -> md.append(' ').append(l).append(" |"));
        md.append("\n|---|");
        labels.forEach(l -> md.append("---:|"));
        md.append('\n');
        for (int i = 0; i < labels.size(); i++) {
            md.append("| ").append(labels.get(i)).append(" |");
            for (int j = 0; j < labels.size(); j++) {
                md.append(' ').append(m[i][j]).append(" |");
            }
            md.append('\n');
        }
    }

    private static String stats(Map<String, Object> s) {
        if (s == null || Integer.valueOf(0).equals(s.get("n"))) {
            return "n/a";
        }
        return "median " + s.get("p50") + ", p95 " + s.get("p95") + " (n=" + s.get("n") + ")";
    }
}
