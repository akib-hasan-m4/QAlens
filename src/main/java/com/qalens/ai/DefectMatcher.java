package com.qalens.ai;

import com.qalens.repository.DefectEmbeddingStore;
import com.qalens.repository.DefectTextRow;
import com.qalens.repository.SimilarDefectRow;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Embeds defect text and finds the nearest defects of a project by cosine similarity (M11). Searching embeds the
 * query text on the fly, so it works for a form that is still being typed. Never throws for model problems.
 */
@Service
public class DefectMatcher {

    static final String SEARCH = "DUPLICATE_SEARCH";
    static final String EMBED = "DEFECT_EMBED";
    static final String VERSION = "defect-embed-v1";
    /** all-minilm reads 256 tokens; more text is cut by the model anyway. */
    static final int MAX_TEXT = 2000;

    private static final Logger log = LoggerFactory.getLogger(DefectMatcher.class);

    private final AiClient client;
    private final AiCallLogger callLog;
    private final DefectEmbeddingStore store;

    DefectMatcher(AiClient client, AiCallLogger callLog, DefectEmbeddingStore store) {
        this.client = client;
        this.callLog = callLog;
        this.store = store;
    }

    /** The {@code limit} defects of the project closest in meaning to the text, leaving out {@code excludeId}. */
    public DefectSearch search(Long projectId, Long excludeId, String title, String description, int limit) {
        String text = text(title, description);
        String hash = CaseGenerator.sha256(VERSION + "\n" + text);
        long started = System.nanoTime();
        String model = "unknown";
        try {
            AiEmbeddings query = client.embed(List.of(text));
            model = query.model();
            List<SimilarDefectRow> rows = store.nearest(projectId, excludeId, model, query.vectors().get(0), limit);
            long ms = CaseGenerator.elapsedMs(started);
            callLog.record(projectId, SEARCH, model, VERSION, hash, ms, query.tokensIn(), null, "OK", null,
                    "candidates=" + rows.size());
            return new DefectSearch(true, null, rows, model, ms);
        } catch (AiUnavailableException e) {
            long ms = CaseGenerator.elapsedMs(started);
            callLog.record(projectId, SEARCH, model, VERSION, hash, ms, null, null, "ERROR", e.getMessage(), null);
            return DefectSearch.unavailable(
                    "Suggestions are not available right now because the embedding model cannot be reached.", ms);
        }
    }

    /** Embeds one defect unless its text is unchanged since the last time; true if a new vector was stored. */
    public boolean embed(Long projectId, Long defectId, String title, String description) {
        String text = text(title, description);
        String hash = CaseGenerator.sha256(VERSION + "\n" + text);
        long started = System.nanoTime();
        String model = "unknown";
        try {
            AiEmbeddings result = client.embed(List.of(text));
            model = result.model();
            if (store.textHash(defectId, model).filter(hash::equals).isPresent()) {
                return false;
            }
            store.upsert(defectId, model, result.vectors().get(0), hash);
            callLog.record(projectId, EMBED, model, VERSION, hash, CaseGenerator.elapsedMs(started),
                    result.tokensIn(), null, "OK", null, "defect=" + defectId);
            return true;
        } catch (AiUnavailableException e) {
            callLog.record(projectId, EMBED, model, VERSION, hash, CaseGenerator.elapsedMs(started), null, null,
                    "ERROR", e.getMessage(), "defect=" + defectId);
            log.warn("Could not embed defect {}: {}", defectId, e.getMessage());
            return false;
        }
    }

    /**
     * Embeds a batch for the bulk job; one log row per batch.
     *
     * @throws AiUnavailableException so the job can stop instead of skipping every remaining batch
     */
    public int embedBatch(List<DefectTextRow> rows) {
        if (rows.isEmpty()) {
            return 0;
        }
        List<String> texts = rows.stream().map(r -> text(r.title(), r.description())).toList();
        long started = System.nanoTime();
        AiEmbeddings result = client.embed(texts);
        store.upsertAll(rows.stream().map(DefectTextRow::id).toList(), result.model(), result.vectors(),
                texts.stream().map(t -> CaseGenerator.sha256(VERSION + "\n" + t)).toList());
        callLog.record(rows.get(0).projectId(), EMBED, result.model(), VERSION,
                CaseGenerator.sha256(rows.get(0).id() + ".." + rows.get(rows.size() - 1).id()),
                CaseGenerator.elapsedMs(started), result.tokensIn(), null, "OK", null, "batch=" + rows.size());
        return rows.size();
    }

    /** The model name the store uses, as the embedding backend reports it. */
    public String probeModel() {
        return client.embed(List.of("probe")).model();
    }

    static String text(String title, String description) {
        String t = description == null || description.isBlank() ? title : title + ". " + description;
        return t.length() <= MAX_TEXT ? t : t.substring(0, MAX_TEXT);
    }
}
