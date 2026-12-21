package com.qalens.ingest.source;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.qalens.domain.DefectStatus;
import com.qalens.ingest.Dataset;
import com.qalens.ingest.DatasetProject;
import com.qalens.ingest.DefectRecord;
import com.qalens.ingest.IngestException;
import com.qalens.ingest.ReadOptions;
import com.qalens.ingest.ReadStats;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Component;

/**
 * The Eclipse and Mozilla Defect Tracking Dataset (Lamkanfi, Pérez and Demeyer, MSR 2013), v02 JSON layout. A
 * tracker folder ({@code eclipse/} or {@code mozilla/}) holds {@code reports.json} (opening time, current status and
 * resolution per bug) and one file per attribute ({@code short_desc.json}, {@code severity.json}, ...) listing every
 * change to it. The last change is the bug's final value, which is the label triage is evaluated against.
 *
 * <p>One QAlens project is made per product (Platform, JDT, ...). The dataset has summaries but no descriptions, and
 * no link from a duplicate to its original, so bugs closed as duplicates are imported as REJECTED.
 */
@Component
public class BugzillaHistoryReader implements DatasetReader {

    private static final JsonFactory JSON = new JsonFactory();

    @Override
    public String source() {
        return "msr2013";
    }

    @Override
    public Dataset read(Path folder, ReadOptions options) {
        if (!Files.isRegularFile(folder.resolve("reports.json"))) {
            throw new IngestException("No reports.json in " + folder
                    + " (expected the eclipse/ or mozilla/ folder of the MSR 2013 dataset, v02 JSON)");
        }
        String tracker = folder.toAbsolutePath().normalize().getFileName().toString().toLowerCase(Locale.ROOT);
        ReadStats stats = new ReadStats();
        Map<String, Report> reports = reports(folder.resolve("reports.json"));
        Map<String, String> product = finalValues(folder, "product");
        Map<String, String> title = finalValues(folder, "short_desc");
        Map<String, String> severity = finalValues(folder, "severity");
        Map<String, String> priority = finalValues(folder, "priority");
        Map<String, String> component = finalValues(folder, "component");

        Map<String, List<DefectRecord>> byProduct = new TreeMap<>();
        int noPriority = 0;
        for (Map.Entry<String, Report> e : reports.entrySet()) {
            String id = e.getKey();
            Report r = e.getValue();
            String prod = Text.oneLine(product.get(id));
            if (prod == null) {
                stats.read();
                stats.reject("bug without a product");
                continue;
            }
            if (!options.includes(prod)) {
                continue;
            }
            List<DefectRecord> list = byProduct.computeIfAbsent(prod, k -> new ArrayList<>());
            if (options.full(list.size())) {
                continue;
            }
            stats.read();
            String summary = Text.oneLine(title.get(id));
            if (summary == null) {
                stats.reject("bug without a summary");
                continue;
            }
            Mapped mapped = BugzillaLabels.status(r.status, r.resolution);
            String labels = (r.status == null ? "?" : r.status) + " / "
                    + (r.resolution == null || r.resolution.isBlank() ? "no resolution" : r.resolution);
            stats.mapped("status " + labels, mapped.status());
            String sev = Text.oneLine(severity.get(id));
            String pri = Text.oneLine(priority.get(id));
            stats.mapped("severity " + (sev == null ? "(not set)" : sev), BugzillaLabels.severity(sev));
            stats.mapped("priority " + (pri == null ? "(not set)" : pri), BugzillaLabels.priority(pri));
            if (pri == null) {
                noPriority++;
            }
            list.add(new DefectRecord(tracker + ":" + id, Text.truncate(summary, 500), null,
                    BugzillaLabels.severity(sev), BugzillaLabels.priority(pri),
                    Text.truncate(Text.oneLine(component.get(id)), 100), mapped.status(), null,
                    r.opened, labels + ", severity " + (sev == null ? "not set" : sev) + ", priority "
                            + (pri == null ? "not set" : pri)));
        }

        String trackerName = Character.toUpperCase(tracker.charAt(0)) + tracker.substring(1);
        List<DatasetProject> projects = new ArrayList<>();
        byProduct.forEach((prod, defects) -> projects.add(new DatasetProject(
                "msr2013:" + tracker + ":" + prod.toLowerCase(Locale.ROOT), trackerName + " " + prod,
                trackerName + " " + prod + " bugs from the Eclipse and Mozilla Defect Tracking Dataset "
                        + "(Lamkanfi et al., MSR 2013).",
                defects, List.of(), List.of())));
        if (projects.isEmpty()) {
            throw new IngestException("No products matched in " + folder);
        }
        long duplicates = stats.mappings().entrySet().stream()
                .filter(m -> m.getKey().contains("/ DUPLICATE")).mapToLong(Map.Entry::getValue).sum();
        stats.note("The dataset has bug summaries but no descriptions; descriptions are left empty.");
        stats.note("The dataset does not say which bug a duplicate duplicates, so " + duplicates
                + " bugs closed as DUPLICATE were imported as " + DefectStatus.REJECTED + ".");
        stats.note("Severity, priority, component and product are each the bug's final value.");
        if (noPriority > 0) {
            stats.note(noPriority + " bugs never had a priority in the source (imported as MEDIUM); priority "
                    + "triage can only be evaluated on the others.");
        }
        return new Dataset(source(), projects, stats);
    }

    private record Report(OffsetDateTime opened, String status, String resolution) {
    }

    /** {"reports": {"id": {"opening": epoch, "current_status": ..., "current_resolution": ...}, ...}} */
    private static Map<String, Report> reports(Path file) {
        Map<String, Report> out = new java.util.LinkedHashMap<>();
        try (InputStream in = Files.newInputStream(file); JsonParser p = JSON.createParser(in)) {
            enterTopObject(p, file);
            while (p.nextToken() == JsonToken.FIELD_NAME) {
                String id = p.currentName();
                expect(p.nextToken(), JsonToken.START_OBJECT, file);
                Long opening = null;
                String status = null;
                String resolution = null;
                while (p.nextToken() == JsonToken.FIELD_NAME) {
                    String field = p.currentName();
                    JsonToken t = p.nextToken();
                    switch (field) {
                        case "opening" -> opening = t == JsonToken.VALUE_NUMBER_INT ? p.getLongValue() : null;
                        case "current_status" -> status = p.getValueAsString();
                        case "current_resolution" -> resolution = p.getValueAsString();
                        default -> p.skipChildren();
                    }
                }
                out.put(id, new Report(opening == null ? null
                        : OffsetDateTime.ofInstant(Instant.ofEpochSecond(opening), ZoneOffset.UTC),
                        Text.clean(status), Text.clean(resolution)));
            }
        } catch (IOException e) {
            throw new IngestException("Cannot read " + file + ": " + e.getMessage(), e);
        }
        return out;
    }

    /** {"attr": {"id": [{"when": ..., "what": ..., "who": ...}, ...], ...}}: the last "what" per bug. */
    private static Map<String, String> finalValues(Path folder, String attribute) {
        Path file = folder.resolve(attribute + ".json");
        Map<String, String> out = new HashMap<>();
        if (!Files.isRegularFile(file)) {
            return out;
        }
        try (InputStream in = Files.newInputStream(file); JsonParser p = JSON.createParser(in)) {
            enterTopObject(p, file);
            while (p.nextToken() == JsonToken.FIELD_NAME) {
                String id = p.currentName();
                expect(p.nextToken(), JsonToken.START_ARRAY, file);
                String last = null;
                while (p.nextToken() == JsonToken.START_OBJECT) {
                    while (p.nextToken() == JsonToken.FIELD_NAME) {
                        String field = p.currentName();
                        p.nextToken();
                        if (field.equals("what")) {
                            last = p.getValueAsString();
                        } else {
                            p.skipChildren();
                        }
                    }
                }
                if (last != null) {
                    out.put(id, last);
                }
            }
        } catch (IOException e) {
            throw new IngestException("Cannot read " + file + ": " + e.getMessage(), e);
        }
        return out;
    }

    /** Moves past {@code {"name": {} so the next token is the first bug id. */
    private static void enterTopObject(JsonParser p, Path file) throws IOException {
        expect(p.nextToken(), JsonToken.START_OBJECT, file);
        expect(p.nextToken(), JsonToken.FIELD_NAME, file);
        expect(p.nextToken(), JsonToken.START_OBJECT, file);
    }

    private static void expect(JsonToken actual, JsonToken expected, Path file) {
        if (actual != expected) {
            throw new IngestException("Unexpected structure in " + file + ": wanted " + expected + ", found " + actual);
        }
    }
}
