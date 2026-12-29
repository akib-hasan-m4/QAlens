package com.qalens.ai.eval;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.qalens.ai.CaseGenerator;
import com.qalens.ai.GenerationResult;
import com.qalens.ai.Scenario;
import com.qalens.ai.ScenarioGenerator;
import com.qalens.ai.ScenarioResult;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Tries M13 on imported PURE requirements with the configured model and writes {@code eval/results/m13-<date>.json}
 * and {@code .md}. For each requirement: suggest scenarios; turn them into drafts; then suggest again with the first
 * answer given as existing cases, to see how often the model repeats itself. It measures whether answers are usable,
 * not whether the scenarios are good; the listing in the report is there for a person to judge.
 * {@code --spring.profiles.active=eval-m13 [--sample 20] [--out eval/results]}
 */
@Component
@Profile("eval-m13")
class M13Evaluation implements ApplicationRunner {

    private final JdbcTemplate jdbc;
    private final ScenarioGenerator scenarios;
    private final CaseGenerator cases;

    M13Evaluation(JdbcTemplate jdbc, ScenarioGenerator scenarios, CaseGenerator cases) {
        this.jdbc = jdbc;
        this.scenarios = scenarios;
        this.cases = cases;
    }

    record Item(long id, long projectId, String key, String title, String body) {
    }

    record Trial(String key, String requirement, List<Scenario> scenarios, int dropped, String error, long suggestMs,
                 int drafts, boolean draftsOk, long draftMs, int secondNew, int secondDropped) {
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        int sample = Integer.parseInt(opt(args, "sample", "20"));
        // md5 of the source reference: a fixed sample that does not depend on ids or import order
        List<Item> items = jdbc.query("""
                select id, project_id, ext_key, title, body from requirement where source_ref like 'pure:%'
                order by md5(source_ref) limit ?""",
                (rs, i) -> new Item(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getString(5)),
                sample);
        if (items.isEmpty()) {
            throw new IllegalStateException("No PURE requirements are imported");
        }
        // loads the model, so its start-up time is not counted
        scenarios.suggest(items.get(0).projectId(), null, "Warm-up", null, List.of());
        List<Trial> trials = new ArrayList<>();
        for (Item r : items) {
            trials.add(trial(r));
            System.out.println(trials.size() + "/" + items.size() + " " + r.key());
        }
        write(Path.of(opt(args, "out", "eval/results")), trials);
    }

    private Trial trial(Item r) {
        long t0 = System.nanoTime();
        ScenarioResult first = scenarios.suggest(r.projectId(), r.key(), r.title(), r.body(), List.of());
        long suggestMs = ms(t0);
        if (!first.ok()) {
            return new Trial(r.key(), r.title(), List.of(), 0, first.message(), suggestMs, 0, false, 0, 0, 0);
        }
        List<String> titles = first.scenarios().stream().map(Scenario::title).toList();
        long t1 = System.nanoTime();
        GenerationResult drafts = cases.generateFor(r.projectId(), r.key(), r.title(), r.body(), titles);
        long draftMs = ms(t1);
        ScenarioResult second = scenarios.suggest(r.projectId(), r.key(), r.title(), r.body(), titles);
        return new Trial(r.key(), r.title(), first.scenarios(), first.dropped(), null, suggestMs,
                drafts.drafts().size(), drafts.status() == GenerationResult.Status.OK, draftMs,
                second.scenarios().size(), second.dropped());
    }

    private static void write(Path out, List<Trial> all) throws IOException {
        List<Trial> ok = all.stream().filter(t -> t.error() == null).toList();
        int asked = ok.stream().mapToInt(t -> t.scenarios().size()).sum();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("requirements", all.size());
        m.put("usable suggestion answers", ok.size());
        m.put("scenarios per usable answer", ok.isEmpty() ? 0 : Math.round(10.0 * asked / ok.size()) / 10.0);
        m.put("suggestion time, median ms", percentile(ok.stream().map(Trial::suggestMs).toList(), 50));
        m.put("suggestion time, p95 ms", percentile(ok.stream().map(Trial::suggestMs).toList(), 95));
        m.put("usable draft answers", ok.stream().filter(Trial::draftsOk).count());
        m.put("drafts written / scenarios asked", ok.stream().mapToInt(Trial::drafts).sum() + " / " + asked);
        m.put("draft time, median ms", percentile(ok.stream().map(Trial::draftMs).toList(), 50));
        m.put("draft time, p95 ms", percentile(ok.stream().map(Trial::draftMs).toList(), 95));
        m.put("second request: new scenarios", ok.stream().mapToInt(Trial::secondNew).sum());
        m.put("second request: repeats removed", ok.stream().mapToInt(Trial::secondDropped).sum());

        StringBuilder md = new StringBuilder("# M13 scenario trial, " + LocalDate.now() + "\n\n"
                + "Imported PURE requirements, local model. The second request gives the first answer as existing cases."
                + " This measures usable answers and time, not how good the scenarios are.\n\n| Measure | Value |\n"
                + "|---|---:|\n");
        m.forEach((k, v) -> md.append("| ").append(k).append(" | ").append(v).append(" |\n"));
        md.append("\n## Answers, for a person to judge\n");
        for (Trial t : all) {
            md.append("\n**").append(t.key()).append("** ").append(t.requirement().replaceAll("\\s+", " "))
                    .append("\n\n");
            t.scenarios().forEach(s -> md.append("- ").append(s.title()).append(": ").append(s.reason()).append('\n'));
            if (t.error() != null) {
                md.append("- (no answer) ").append(t.error()).append('\n');
            }
        }
        Files.createDirectories(out);
        String name = "m13-" + LocalDate.now();
        new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT).writeValue(out.resolve(name + ".json").toFile(),
                Map.of("summary", m, "trials", all));
        Files.writeString(out.resolve(name + ".md"), md);
        System.out.println(m);
    }

    private static long percentile(List<Long> values, int p) {
        List<Long> sorted = values.stream().sorted().toList();
        return sorted.isEmpty() ? 0 : sorted.get(Math.max(0, (int) Math.ceil(p / 100.0 * sorted.size()) - 1));
    }

    private static long ms(long from) {
        return (System.nanoTime() - from) / 1_000_000;
    }

    private static String opt(ApplicationArguments args, String name, String fallback) {
        List<String> v = args.getOptionValues(name);
        return v == null || v.isEmpty() ? fallback : v.get(0);
    }
}
