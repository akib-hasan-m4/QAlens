package com.qalens.ai;

import com.qalens.domain.Organization;
import com.qalens.repository.DefectEmbeddingStore;
import com.qalens.repository.DefectTextRow;
import com.qalens.repository.OrganizationRepository;
import java.util.List;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Embeds every defect of an organisation that has no embedding yet, e.g. after a dataset import:
 * {@code --spring.profiles.active=embed --org acme [--project 12] [--limit 5000]}. Safe to run again: embedded
 * defects are skipped. New and edited defects are embedded by the application itself.
 */
@Component
@Profile("embed")
class DefectEmbeddingRunner implements ApplicationRunner {

    static final int BATCH = 128;

    private final DefectMatcher matcher;
    private final DefectEmbeddingStore store;
    private final OrganizationRepository orgs;

    DefectEmbeddingRunner(DefectMatcher matcher, DefectEmbeddingStore store, OrganizationRepository orgs) {
        this.matcher = matcher;
        this.store = store;
        this.orgs = orgs;
    }

    @Override
    public void run(ApplicationArguments args) {
        String slug = one(args, "org");
        if (slug == null) {
            throw new IllegalArgumentException("Usage: --org <slug> [--project <id>] [--limit <n>]");
        }
        Organization org = orgs.findBySlug(slug)
                .orElseThrow(() -> new IllegalArgumentException("No organisation " + slug));
        Long project = one(args, "project") == null ? null : Long.valueOf(one(args, "project"));
        long limit = one(args, "limit") == null ? Long.MAX_VALUE : Long.parseLong(one(args, "limit"));
        String model = matcher.probeModel();
        long started = System.nanoTime();
        long done = 0;
        long after = 0;
        long nextReport = 10_000;
        while (done < limit) {
            List<DefectTextRow> batch = store.missing(org.getId(), project, model, after,
                    (int) Math.min(BATCH, limit - done));
            if (batch.isEmpty()) {
                break;
            }
            done += matcher.embedBatch(batch);
            after = batch.get(batch.size() - 1).id();
            if (done >= nextReport) {
                System.out.printf("  %,d embedded (%.0f per second)%n", done, rate(done, started));
                nextReport += 10_000;
            }
        }
        System.out.printf("Embedded %,d defects with %s in %.1f s (%.0f per second); %,d now have embeddings.%n",
                done, model, (System.nanoTime() - started) / 1e9, rate(done, started), store.count(org.getId(), model));
    }

    private static double rate(long done, long started) {
        double seconds = (System.nanoTime() - started) / 1e9;
        return seconds == 0 ? 0 : done / seconds;
    }

    private static String one(ApplicationArguments args, String name) {
        List<String> values = args.getOptionValues(name);
        return values == null || values.isEmpty() ? null : values.get(0);
    }
}
