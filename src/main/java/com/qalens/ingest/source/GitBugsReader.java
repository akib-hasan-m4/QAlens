package com.qalens.ingest.source;

import com.qalens.domain.DefectSeverity;
import com.qalens.domain.DefectStatus;
import com.qalens.ingest.Dataset;
import com.qalens.ingest.DatasetProject;
import com.qalens.ingest.DefectRecord;
import com.qalens.ingest.DuplicatePair;
import com.qalens.ingest.IngestException;
import com.qalens.ingest.ReadOptions;
import com.qalens.ingest.ReadStats;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.springframework.stereotype.Component;

/**
 * GitBugs (Patil 2025, CC BY 4.0). The folder holds, per project, {@code <name>_bugs.csv} (Summary, Issue id, Status,
 * Priority, Resolution, Created, Description) and the duplicate pairs in {@code <name>_bugs-train.csv} and
 * {@code <name>_bugs-test.csv} (Issue id, Duplicate id).
 *
 * <p>The pairs are unordered: in about half of them the first column is the report closed as a duplicate, in the
 * other half the second. A pair is oriented by the resolution (the member resolved as "Duplicate" is the duplicate)
 * and, when that does not decide it, by age (the later issue duplicates the earlier). Every pair becomes evaluation
 * ground truth; only a member the tracker itself closed as "Duplicate" also gets the DUPLICATE status and link.
 */
@Component
public class GitBugsReader implements DatasetReader {

    private static final DateTimeFormatter CREATED = DateTimeFormatter.ofPattern("dd/MMM/yy HH:mm", Locale.ENGLISH);
    /** Project names as the projects write them. */
    private static final Map<String, String> DISPLAY = Map.of("cassandra", "Apache Cassandra", "hadoop",
            "Apache Hadoop", "hbase", "Apache HBase", "spark", "Apache Spark", "firefox", "Firefox",
            "thunderbird", "Thunderbird", "seamonkey", "SeaMonkey", "mozillacore", "Mozilla Core");
    private static final CSVFormat CSV = CSVFormat.RFC4180.builder().setHeader().setSkipHeaderRecord(true)
            .setIgnoreSurroundingSpaces(false).get();

    @Override
    public String source() {
        return "gitbugs";
    }

    @Override
    public Dataset read(Path folder, ReadOptions options) {
        if (!Files.isDirectory(folder)) {
            throw new IngestException("GitBugs folder not found: " + folder);
        }
        ReadStats stats = new ReadStats();
        List<DatasetProject> projects = new ArrayList<>();
        for (String name : projectNames(folder)) {
            if (options.includes(name)) {
                projects.add(project(folder, name, options, stats));
            }
        }
        if (projects.isEmpty()) {
            throw new IngestException("No GitBugs project files (<name>_bugs.csv) matched in " + folder);
        }
        stats.note("GitBugs has no severity field; every imported defect gets MEDIUM severity.");
        stats.note("Pairs are oriented by resolution (the one closed as Duplicate is the duplicate), else by age.");
        return new Dataset(source(), projects, stats);
    }

    private static List<String> projectNames(Path folder) {
        try (Stream<Path> files = Files.list(folder)) {
            return files.map(p -> p.getFileName().toString())
                    .filter(f -> f.endsWith("_bugs.csv"))
                    .map(f -> f.substring(0, f.length() - "_bugs.csv".length()))
                    .sorted().toList();
        } catch (IOException e) {
            throw new IngestException("Cannot list " + folder, e);
        }
    }

    private DatasetProject project(Path folder, String name, ReadOptions options, ReadStats stats) {
        String prefix = "gitbugs:" + name.toLowerCase(Locale.ROOT) + ":";
        Map<String, Row> rows = bugs(folder.resolve(name + "_bugs.csv"), options, stats);

        Map<String, DuplicatePair> pairs = new LinkedHashMap<>();
        Map<String, String> duplicateOf = new HashMap<>();
        readPairs(folder.resolve(name + "_bugs-train.csv"), DuplicatePair.Split.TRAIN, rows, prefix, pairs,
                duplicateOf, stats);
        readPairs(folder.resolve(name + "_bugs-test.csv"), DuplicatePair.Split.TEST, rows, prefix, pairs,
                duplicateOf, stats);
        if (!Files.exists(folder.resolve(name + "_bugs-train.csv"))
                && !Files.exists(folder.resolve(name + "_bugs-test.csv"))) {
            readPairs(folder.resolve(name + "_bugs-combined.csv"), DuplicatePair.Split.TEST, rows, prefix, pairs,
                    duplicateOf, stats);
        }

        List<DefectRecord> defects = new ArrayList<>(rows.size());
        for (Row row : rows.values()) {
            Mapped mapped = row.mapped;
            DefectStatus status = mapped.status();
            String original = null;
            if (mapped.duplicate() && duplicateOf.containsKey(row.id)) {
                status = DefectStatus.DUPLICATE;
                original = prefix + duplicateOf.get(row.id);
            }
            stats.mapped("status " + labels(row), status);
            defects.add(new DefectRecord(prefix + row.id, row.title, row.description, DefectSeverity.MEDIUM,
                    JiraLabels.priority(row.priority), null, status, original, row.created, labels(row)));
        }
        String display = DISPLAY.getOrDefault(name.toLowerCase(Locale.ROOT),
                Character.toUpperCase(name.charAt(0)) + name.substring(1));
        return new DatasetProject("gitbugs:" + name.toLowerCase(Locale.ROOT), display + " (GitBugs)",
                display + " bug reports from the GitBugs dataset (Patil 2025, CC BY 4.0).",
                defects, List.of(), List.copyOf(pairs.values()));
    }

    private static String labels(Row row) {
        return (row.status == null ? "?" : row.status) + " / " + (row.resolution == null ? "unresolved" : row.resolution);
    }

    private Map<String, Row> bugs(Path file, ReadOptions options, ReadStats stats) {
        Map<String, Row> rows = new LinkedHashMap<>();
        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8);
             CSVParser csv = CSV.parse(in)) {
            for (CSVRecord rec : csv) {
                if (options.full(rows.size())) {
                    break;
                }
                stats.read();
                String id = Text.clean(get(rec, "Issue id"));
                String title = Text.oneLine(get(rec, "Summary"));
                if (id == null || !id.chars().allMatch(Character::isDigit)) {
                    stats.reject("row without a numeric Issue id");
                    continue;
                }
                if (title == null) {
                    stats.reject("row without a Summary");
                    continue;
                }
                if (rows.containsKey(id)) {
                    stats.reject("repeated Issue id");
                    continue;
                }
                Row row = new Row(id, Text.truncate(title, 500), Text.clean(get(rec, "Description")),
                        Text.clean(get(rec, "Status")), Text.clean(get(rec, "Priority")),
                        Text.clean(get(rec, "Resolution")), created(get(rec, "Created"), stats));
                rows.put(id, row);
            }
        } catch (IOException | IllegalStateException | java.io.UncheckedIOException e) {
            throw new IngestException("Cannot read " + file + ": " + e.getMessage(), e);
        }
        return rows;
    }

    /**
     * Adds the pairs in {@code file}, keyed by the two issues regardless of order. The published files list some
     * pairs more than once (also reversed), and put some pairs in both the train and the test file. A pair is kept
     * once, and a pair found in both files is TEST only, so the splits stay disjoint: nothing used to report a
     * result can have been used to calibrate.
     */
    private static void readPairs(Path file, DuplicatePair.Split split, Map<String, Row> rows, String prefix,
                                  Map<String, DuplicatePair> pairs, Map<String, String> duplicateOf, ReadStats stats) {
        if (!Files.exists(file)) {
            return;
        }
        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8);
             CSVParser csv = CSV.parse(in)) {
            for (CSVRecord rec : csv) {
                Row a = rows.get(Text.clean(get(rec, "Issue id")));
                Row b = rows.get(Text.clean(get(rec, "Duplicate id")));
                if (a == null || b == null) {
                    stats.warn("duplicate pair naming an issue that was not imported");
                    continue;
                }
                if (a == b) {
                    stats.warn("duplicate pair of an issue with itself");
                    continue;
                }
                Row dup;
                Row original;
                if (a.mapped.duplicate() != b.mapped.duplicate()) {
                    dup = a.mapped.duplicate() ? a : b;
                } else {
                    dup = Long.parseLong(a.id) > Long.parseLong(b.id) ? a : b;
                }
                original = dup == a ? b : a;
                String key = dup.id + "/" + original.id;
                DuplicatePair before = pairs.get(key);
                if (before == null) {
                    pairs.put(key, new DuplicatePair(prefix + dup.id, prefix + original.id, split));
                } else if (before.split() != split) {
                    stats.warn("pair in both the train and the test file (kept as TEST only)");
                    pairs.put(key, new DuplicatePair(prefix + dup.id, prefix + original.id,
                            DuplicatePair.Split.TEST));
                } else {
                    stats.warn("pair listed more than once in the same file (kept once)");
                }
                if (dup.mapped.duplicate()) {
                    duplicateOf.putIfAbsent(dup.id, original.id);
                }
            }
        } catch (IOException | IllegalStateException | java.io.UncheckedIOException e) {
            throw new IngestException("Cannot read " + file + ": " + e.getMessage(), e);
        }
    }

    private static String get(CSVRecord rec, String column) {
        return rec.isMapped(column) && rec.isSet(column) ? rec.get(column) : null;
    }

    private static OffsetDateTime created(String value, ReadStats stats) {
        String v = Text.clean(value);
        if (v == null) {
            return null;
        }
        try {
            return LocalDateTime.parse(v, CREATED).atOffset(ZoneOffset.UTC);
        } catch (DateTimeParseException e) {
            stats.warn("unreadable Created date (imported with today's date)");
            return null;
        }
    }

    private static final class Row {
        final String id;
        final String title;
        final String description;
        final String status;
        final String priority;
        final String resolution;
        final OffsetDateTime created;
        final Mapped mapped;

        Row(String id, String title, String description, String status, String priority, String resolution,
            OffsetDateTime created) {
            this.id = id;
            this.title = title;
            this.description = description;
            this.status = status;
            this.priority = priority;
            this.resolution = resolution;
            this.created = created;
            this.mapped = JiraLabels.status(status, resolution);
        }
    }
}
