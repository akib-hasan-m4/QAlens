package com.qalens.ingest;

import com.qalens.domain.ImportDetails.ProjectResult;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * The command-line entry point (spec M10: a CLI profile, not an HTTP endpoint). Example:
 *
 * <pre>
 * ./mvnw spring-boot:run -Dspring-boot.run.profiles=ingest -Dspring-boot.run.arguments="\
 *   --source=gitbugs --path=data/datasets/gitbugs --org=acme --owner=admin@acme.test"
 * </pre>
 *
 * Optional: {@code --only=spark,hbase} to take some sub-projects, {@code --limit=500} to cap records per project.
 * Prints a reconciliation report; a failed import ends the process with a non-zero exit code.
 */
@Component
@Profile("ingest")
@Order(Ordered.LOWEST_PRECEDENCE)
public class IngestRunner implements ApplicationRunner {

    private final IngestService ingest;

    public IngestRunner(IngestService ingest) {
        this.ingest = ingest;
    }

    @Override
    public void run(ApplicationArguments args) {
        String source = one(args, "source");
        String path = one(args, "path");
        if (source == null || path == null || one(args, "org") == null || one(args, "owner") == null) {
            throw new IngestException("Usage: --source=<" + String.join("|", ingest.sources())
                    + "> --path=<folder> --org=<slug> --owner=<email> [--only=a,b] [--limit=N]");
        }
        Set<String> only = one(args, "only") == null ? Set.of()
                : Arrays.stream(one(args, "only").split(",")).collect(Collectors.toSet());
        int limit;
        try {
            limit = one(args, "limit") == null ? 0 : Integer.parseInt(one(args, "limit"));
        } catch (NumberFormatException e) {
            throw new IngestException("--limit must be a whole number");
        }
        IngestOutcome outcome = ingest.run(new IngestRequest(source, Path.of(path), one(args, "org"),
                one(args, "owner"), new ReadOptions(only, limit)));
        System.out.println(report(outcome));
    }

    private static String one(ApplicationArguments args, String name) {
        List<String> values = args.getOptionValues(name);
        return values == null || values.isEmpty() ? null : values.get(0);
    }

    static String report(IngestOutcome o) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("%n=== Import #%d (%s) finished in %.1f s ===%n", o.runId(), o.source(),
                o.millis() / 1000.0));
        sb.append(String.format("Rows read %d · created %d · already imported %d · rejected %d%n%n",
                o.rowsRead(), o.created(), o.skipped(), o.rejected()));
        sb.append(String.format("%-28s %-8s %8s %8s %8s %8s %8s%n", "Project", "Key", "Read", "Created",
                "Skipped", "Dup link", "Pairs"));
        for (ProjectResult p : o.details().projects()) {
            int read = p.defectsRead() + p.requirementsRead();
            int created = p.defectsCreated() + p.requirementsCreated();
            int skipped = p.defectsSkipped() + p.requirementsSkipped();
            sb.append(String.format("%-28s %-8s %8d %8d %8d %8d %8s%n", trim(p.name(), 28), p.key(), read, created, skipped, p.duplicatesLinked(),
                    p.pairsCreated() + "/" + p.pairsRead()));
        }
        section(sb, "Label mapping", o.details().mappings());
        section(sb, "Rejected", o.details().rejected());
        section(sb, "Warnings", o.details().warnings());
        if (!o.details().notes().isEmpty()) {
            sb.append(String.format("%nNotes%n"));
            o.details().notes().forEach(n -> sb.append("  - ").append(n).append(System.lineSeparator()));
        }
        return sb.toString();
    }

    private static void section(StringBuilder sb, String title, Map<String, Integer> counts) {
        if (counts.isEmpty()) {
            return;
        }
        sb.append(String.format("%n%s%n", title));
        counts.forEach((k, v) -> sb.append(String.format("  %7d  %s%n", v, k)));
    }

    private static String trim(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }
}
