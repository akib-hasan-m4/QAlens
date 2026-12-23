package com.qalens.ai.eval;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.qalens.ai.DefectMatcher;
import com.qalens.ai.DefectSearch;
import com.qalens.ai.TriageDecider;
import com.qalens.ai.TriageDecision;
import com.qalens.ai.TriageVote;
import com.qalens.repository.DefectEmbeddingStore;
import com.qalens.repository.SimilarDefectRow;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Measures M11 on the imported datasets and writes {@code eval/results/m11-<date>.json} and {@code .md}:
 * <ul>
 * <li>Duplicates (GitBugs pairs): Recall@1/5/10 and MRR on TEST; the display threshold is chosen on TRAIN as the
 * cut-off with the best F1 over the top-5 candidates the form would show, then reported on TEST.</li>
 * <li>Triage: majority-class baseline, neighbour vote, and vote + decision model, with accuracy, macro-F1, per-class
 * scores and confusion matrices. Severity and component on Eclipse; priority on GitBugs (Jira priorities). Eclipse
 * priorities are mostly unset in the source data, so they are not used as ground truth.</li>
 * </ul>
 * {@code --spring.profiles.active=eval [--sample 2000] [--ai-sample 300] [--out eval/results]}
 */
@Component
@Profile("eval")
class M11Evaluation implements ApplicationRunner {

    static final int K = 10;
    static final int SHOWN = 5;

    private final JdbcTemplate jdbc;
    private final DefectEmbeddingStore store;
    private final DefectMatcher matcher;
    private final TriageDecider decider;

    M11Evaluation(JdbcTemplate jdbc, DefectEmbeddingStore store, DefectMatcher matcher, TriageDecider decider) {
        this.jdbc = jdbc;
        this.store = store;
        this.matcher = matcher;
        this.decider = decider;
    }

    record Pair(long dup, long original, long projectId, String split) {
    }

    record Query(long id, long projectId, String title, String description, String severity, String priority,
                 String component) {
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        int sample = Integer.parseInt(opt(args, "sample", "2000"));
        int aiSample = Integer.parseInt(opt(args, "ai-sample", "300"));
        Path out = Path.of(opt(args, "out", "eval/results"));
        String model = jdbc.queryForObject(
                "select model from defect_embedding group by model order by count(*) desc limit 1", String.class);
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("date", LocalDate.now().toString());
        report.put("embeddingModel", model);
        report.put("embeddedDefects", jdbc.queryForObject("select count(*) from defect_embedding", Long.class));
        report.put("duplicates", duplicates(model));
        report.put("triage", triage(model, sample, aiSample));
        report.put("latency", latency());
        Files.createDirectories(out);
        String name = "m11-" + LocalDate.now();
        new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT).writeValue(out.resolve(name + ".json").toFile(),
                report);
        String md = Markdown.render(report);
        Files.writeString(out.resolve(name + ".md"), md);
        System.out.println(md);
        System.out.println("Wrote " + out.resolve(name + ".json") + " and " + out.resolve(name + ".md"));
    }

    // ---------------------------------------------------------------- duplicates

    private Map<String, Object> duplicates(String model) {
        List<Pair> pairs = jdbc.query("""
                select p.defect_id, p.original_id, d.project_id, p.split from dataset_duplicate_pair p
                join defect d on d.id = p.defect_id
                where exists (select 1 from defect_embedding e where e.defect_id = p.defect_id)
                  and exists (select 1 from defect_embedding e where e.defect_id = p.original_id)
                order by p.defect_id, p.original_id""",
                (rs, i) -> new Pair(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getString(4)));
        // a query can have more than one known original; any of them counts as a hit
        Map<Long, List<Pair>> byQuery = pairs.stream().collect(Collectors.groupingBy(Pair::dup, LinkedHashMap::new,
                Collectors.toList()));
        List<double[]> trainCandidates = new ArrayList<>(); // {similarity, isOriginal}
        List<double[]> testCandidates = new ArrayList<>();
        int trainQueries = 0;
        int testQueries = 0;
        int[] hits = new int[K + 1];
        double reciprocal = 0;
        for (var e : byQuery.entrySet()) {
            Pair first = e.getValue().get(0);
            var originals = e.getValue().stream().map(Pair::original).collect(Collectors.toSet());
            boolean test = e.getValue().stream().anyMatch(p -> p.split().equals("TEST"));
            String vector = store.vectorOf(first.dup(), model).orElseThrow();
            List<SimilarDefectRow> rows = store.nearest(first.projectId(), first.dup(), model, vector, K);
            List<double[]> into = test ? testCandidates : trainCandidates;
            for (int i = 0; i < Math.min(SHOWN, rows.size()); i++) {
                into.add(new double[] {rows.get(i).similarity(), originals.contains(rows.get(i).id()) ? 1 : 0});
            }
            if (test) {
                testQueries++;
                for (int i = 0; i < rows.size(); i++) {
                    if (originals.contains(rows.get(i).id())) {
                        for (int k = i + 1; k <= K; k++) {
                            hits[k]++;
                        }
                        reciprocal += 1.0 / (i + 1);
                        break;
                    }
                }
            } else {
                trainQueries++;
            }
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("dataset", "GitBugs duplicate pairs (Cassandra, Hadoop, HBase, Spark)");
        r.put("trainQueries", trainQueries);
        r.put("testQueries", testQueries);
        r.put("recallAt1", ratio(hits[1], testQueries));
        r.put("recallAt5", ratio(hits[5], testQueries));
        r.put("recallAt10", ratio(hits[10], testQueries));
        r.put("mrrAt10", testQueries == 0 ? 0 : round(reciprocal / testQueries));
        double best = 0;
        double bestF1 = -1;
        for (int t = 30; t <= 99; t++) {
            double[] prf = threshold(trainCandidates, trainQueries, t / 100.0);
            if (prf[2] > bestF1) {
                bestF1 = prf[2];
                best = t / 100.0;
            }
        }
        double[] train = threshold(trainCandidates, trainQueries, best);
        double[] test = threshold(testCandidates, testQueries, best);
        r.put("threshold", best);
        r.put("thresholdTrain", Map.of("precision", round(train[0]), "recall", round(train[1]), "f1", round(train[2])));
        r.put("thresholdTest", Map.of("precision", round(test[0]), "recall", round(test[1]), "f1", round(test[2])));
        r.put("similarityOfTruePairs", summary(pairs.stream().filter(p -> p.split().equals("TEST"))
                .map(p -> jdbc.queryForObject("""
                        select 1 - (a.embedding <=> b.embedding) from defect_embedding a, defect_embedding b
                        where a.defect_id = ? and b.defect_id = ?""", Double.class, p.dup(), p.original()))
                .toList()));
        return r;
    }

    /**
     * Precision: share of shown candidates (top 5 at or above {@code t}) that are a true original. Recall: share of
     * queries whose original is shown.
     */
    static double[] threshold(List<double[]> candidates, int queries, double t) {
        int shown = 0;
        int correct = 0;
        for (double[] c : candidates) {
            if (c[0] >= t) {
                shown++;
                if (c[1] == 1) {
                    correct++;
                }
            }
        }
        double precision = shown == 0 ? 0 : (double) correct / shown;
        double recall = queries == 0 ? 0 : (double) correct / queries;
        double f1 = precision + recall == 0 ? 0 : 2 * precision * recall / (precision + recall);
        return new double[] {precision, recall, f1};
    }

    // ---------------------------------------------------------------- triage

    private Map<String, Object> triage(String model, int sample, int aiSample) {
        Map<String, Object> r = new LinkedHashMap<>();
        List<Query> eclipse = sample("eclipse:%", sample);
        List<Query> gitbugs = sample("gitbugs:%", sample);
        r.put("severity", field(model, "severity", "Eclipse (CDT, JDT, PDE, Platform)", eclipse, Query::severity,
                SimilarDefectRow::severity, true, aiSample,
                List.of("LOW", "MEDIUM", "HIGH", "CRITICAL"), "Severity is how badly the fault hurts users."));
        r.put("priority", field(model, "priority", "GitBugs (Jira priorities)", gitbugs, Query::priority,
                SimilarDefectRow::priority, true, aiSample,
                List.of("LOW", "MEDIUM", "HIGH", "URGENT"), "Priority is how soon it should be fixed."));
        r.put("component", field(model, "component", "Eclipse (CDT, JDT, PDE, Platform)", eclipse, Query::component,
                SimilarDefectRow::component, false, 0, List.of(), null));
        return r;
    }

    /** A deterministic sample (by hash of id) of embedded defects whose source matches {@code pattern}. */
    private List<Query> sample(String pattern, int n) {
        return jdbc.query("""
                select d.id, d.project_id, d.title, d.description, d.severity, d.priority, d.component from defect d
                where d.source_ref like ? and exists (select 1 from defect_embedding e where e.defect_id = d.id)
                order by md5(d.id::text) limit ?""",
                (rs, i) -> new Query(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getString(5),
                        rs.getString(6), rs.getString(7)), pattern, n);
    }

    private <T> Map<String, Object> field(String model, String field, String dataset, List<Query> queries,
                                          Function<Query, String> truthOf, Function<SimilarDefectRow, T> labelOf,
                                          boolean withAi, int aiSample, List<String> options, String meaning) {
        Map<Long, Map<String, Long>> perProject = new LinkedHashMap<>();
        Classification baseline = new Classification();
        Classification vote = new Classification();
        Classification aiVote = new Classification();
        Classification ai = new Classification();
        List<Long> aiLatency = new ArrayList<>();
        int aiFailures = 0;
        int aiDone = 0;
        for (Query q : queries) {
            String truth = truthOf.apply(q);
            if (truth == null) {
                continue;
            }
            String majority = majority(perProject, q.projectId(), field);
            String vector = store.vectorOf(q.id(), model).orElseThrow();
            List<SimilarDefectRow> rows = store.nearest(q.projectId(), q.id(), model, vector, K);
            var tally = TriageVote.count(rows.stream().map(n -> {
                T label = labelOf.apply(n);
                return new TriageVote.Ballot(label == null ? null : label.toString(), n.similarity());
            }).toList());
            String voted = tally.map(TriageVote.Tally::winner).orElse(majority);
            baseline.add(truth, majority);
            vote.add(truth, voted);
            if (withAi && aiDone < aiSample) {
                aiDone++;
                Map<String, Integer> votes = new LinkedHashMap<>();
                tally.ifPresent(t -> t.counts().forEach((k, v) -> votes.put(label(k), v)));
                TriageDecision d = decider.decide(q.projectId(), field, meaning,
                        options.stream().map(M11Evaluation::label).toList(), q.title(), q.description(), votes);
                aiVote.add(truth, voted);
                if (d.ok()) {
                    ai.add(truth, options.get(d.choice()));
                    aiLatency.add(d.latencyMs());
                } else {
                    aiFailures++;
                    ai.add(truth, voted); // the app shows the vote when the model fails
                }
            }
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("dataset", dataset);
        r.put("queries", vote.size());
        r.put("baseline", scores(baseline));
        r.put("vote", scores(vote));
        if (withAi) {
            Map<String, Object> a = new LinkedHashMap<>();
            a.put("queries", ai.size());
            a.put("voteOnSameQueries", scores(aiVote));
            a.put("ai", scores(ai));
            a.put("failures", aiFailures);
            a.put("latencyMs", summary(aiLatency.stream().map(Long::doubleValue).toList()));
            r.put("decisionModel", a);
        }
        return r;
    }

    /** The most common label in the project, from the database; cached per project. */
    private String majority(Map<Long, Map<String, Long>> cache, long projectId, String field) {
        Map<String, Long> counts = cache.computeIfAbsent(projectId, p -> {
            Map<String, Long> m = new LinkedHashMap<>();
            jdbc.query("select " + column(field) + ", count(*) from defect where project_id = ? and " + column(field)
                    + " is not null group by 1 order by 2 desc", rs -> {
                        m.put(rs.getString(1), rs.getLong(2));
                    }, p);
            return m;
        });
        return counts.isEmpty() ? "" : counts.keySet().iterator().next();
    }

    private static String column(String field) {
        return switch (field) {
            case "severity" -> "severity";
            case "priority" -> "priority";
            case "component" -> "component";
            default -> throw new IllegalArgumentException(field);
        };
    }

    private static Map<String, Object> scores(Classification c) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("accuracy", round(c.accuracy()));
        s.put("macroF1", round(c.macroF1()));
        List<String> labels = c.labels();
        if (labels.size() <= 12) {
            Map<String, Object> per = new LinkedHashMap<>();
            c.perClass().forEach((k, v) -> per.put(k, Map.of("precision", round(v[0]), "recall", round(v[1]),
                    "f1", round(v[2]), "support", (int) v[3])));
            s.put("perClass", per);
            s.put("labels", labels);
            s.put("confusion", c.confusion());
        }
        return s;
    }

    // ---------------------------------------------------------------- latency

    /** End-to-end suggestion search (embed the text, then search) on 100 sampled defect texts. */
    private Map<String, Object> latency() {
        List<Query> qs = sample("gitbugs:%", 100);
        List<Double> ms = new ArrayList<>();
        for (Query q : qs) {
            DefectSearch s = matcher.search(q.projectId(), q.id(), q.title(), q.description(), K);
            if (s.ok()) {
                ms.add((double) s.latencyMs());
            }
        }
        return Map.of("duplicateSearchMs", summary(ms));
    }

    // ---------------------------------------------------------------- helpers

    static Map<String, Object> summary(List<Double> values) {
        if (values.isEmpty()) {
            return Map.of("n", 0);
        }
        double[] v = values.stream().mapToDouble(Double::doubleValue).sorted().toArray();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("n", v.length);
        m.put("mean", round(Arrays.stream(v).average().orElse(0)));
        m.put("p50", round(v[(int) Math.floor(0.50 * (v.length - 1))]));
        m.put("p95", round(v[(int) Math.floor(0.95 * (v.length - 1))]));
        m.put("min", round(v[0]));
        m.put("max", round(v[v.length - 1]));
        return m;
    }

    static double ratio(int a, int b) {
        return b == 0 ? 0 : round((double) a / b);
    }

    static double round(double x) {
        return Math.round(x * 1000) / 1000.0;
    }

    static String label(String enumName) {
        String lower = enumName.toLowerCase(Locale.ROOT);
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }

    private static String opt(ApplicationArguments args, String name, String fallback) {
        List<String> v = args.getOptionValues(name);
        return v == null || v.isEmpty() ? fallback : v.get(0);
    }
}
