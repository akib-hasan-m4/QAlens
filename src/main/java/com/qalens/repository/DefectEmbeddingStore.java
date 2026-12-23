package com.qalens.repository;

import com.qalens.domain.DefectPriority;
import com.qalens.domain.DefectSeverity;
import com.qalens.domain.DefectStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Defect embeddings in pgvector. Plain SQL: the vector search needs per-transaction pgvector settings, which a
 * derived query cannot set. Every search takes the project, which the caller has already authorized.
 */
@Repository
public class DefectEmbeddingStore {

    /** How many index candidates HNSW keeps while searching; more is slower but finds more within one project. */
    static final int EF_SEARCH = 200;

    private final JdbcTemplate jdbc;

    public DefectEmbeddingStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Saves or replaces the embedding of one defect. */
    @Transactional
    public void upsert(Long defectId, String model, float[] vector, String textHash) {
        jdbc.update("""
                insert into defect_embedding (defect_id, model, embedding, text_hash)
                values (?, ?, cast(? as vector), ?)
                on conflict (defect_id) do update
                  set model = excluded.model, embedding = excluded.embedding, text_hash = excluded.text_hash,
                      created_at = now()""", defectId, model, literal(vector), textHash);
    }

    /** Saves or replaces many embeddings in one JDBC batch; {@code vectors} and {@code hashes} follow {@code ids}. */
    @Transactional
    public void upsertAll(List<Long> ids, String model, List<float[]> vectors, List<String> hashes) {
        List<Object[]> rows = new ArrayList<>(ids.size());
        for (int i = 0; i < ids.size(); i++) {
            rows.add(new Object[] {ids.get(i), model, literal(vectors.get(i)), hashes.get(i)});
        }
        jdbc.batchUpdate("""
                insert into defect_embedding (defect_id, model, embedding, text_hash)
                values (?, ?, cast(? as vector), ?)
                on conflict (defect_id) do update
                  set model = excluded.model, embedding = excluded.embedding, text_hash = excluded.text_hash,
                      created_at = now()""", rows);
    }

    /** The hash of the text the defect was last embedded from under {@code model}, if any. */
    @Transactional(readOnly = true)
    public Optional<String> textHash(Long defectId, String model) {
        return jdbc.query("select text_hash from defect_embedding where defect_id = ? and model = ?",
                (rs, i) -> rs.getString(1), defectId, model).stream().filter(h -> h != null).findFirst();
    }

    /** The stored vector of a defect under {@code model}, as pgvector text; used by the evaluation. */
    @Transactional(readOnly = true)
    public Optional<String> vectorOf(Long defectId, String model) {
        return jdbc.query("select embedding::text from defect_embedding where defect_id = ? and model = ?",
                (rs, i) -> rs.getString(1), defectId, model).stream().findFirst();
    }

    /** Defects with no embedding under {@code model}, by id after {@code afterId}; all projects when null. */
    @Transactional(readOnly = true)
    public List<DefectTextRow> missing(Long orgId, Long projectId, String model, long afterId, int limit) {
        return jdbc.query("""
                select d.id, d.project_id, d.title, d.description from defect d
                join project p on p.id = d.project_id
                where p.org_id = ? and (cast(? as bigint) is null or d.project_id = ?) and d.id > ?
                  and not exists (select 1 from defect_embedding e where e.defect_id = d.id and e.model = ?)
                order by d.id limit ?""",
                (rs, i) -> new DefectTextRow(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4)),
                orgId, projectId, projectId, afterId, model, limit);
    }

    @Transactional(readOnly = true)
    public long count(Long orgId, String model) {
        Long n = jdbc.queryForObject("""
                select count(*) from defect_embedding e join defect d on d.id = e.defect_id
                join project p on p.id = d.project_id where p.org_id = ? and e.model = ?""", Long.class, orgId, model);
        return n == null ? 0 : n;
    }

    /**
     * The {@code limit} defects of the project closest to {@code vector}, most similar first, leaving out
     * {@code excludeId}. pgvector's iterative scan keeps searching the index until enough rows of this project are
     * found; without it a small project among many vectors could get no rows at all.
     */
    @Transactional(readOnly = true)
    public List<SimilarDefectRow> nearest(Long projectId, Long excludeId, String model, float[] vector, int limit) {
        return nearest(projectId, excludeId, model, literal(vector), limit);
    }

    @Transactional(readOnly = true)
    public List<SimilarDefectRow> nearest(Long projectId, Long excludeId, String model, String vectorLiteral,
                                          int limit) {
        jdbc.queryForObject("select set_config('hnsw.iterative_scan', 'relaxed_order', true)", String.class);
        jdbc.queryForObject("select set_config('hnsw.ef_search', ?, true)", String.class,
                Integer.toString(Math.max(EF_SEARCH, limit)));
        List<SimilarDefectRow> rows = new ArrayList<>(jdbc.query("""
                select d.id, d.title, d.status, d.severity, d.priority, d.component, d.duplicate_of_id,
                       1 - (e.embedding <=> cast(? as vector)) as similarity
                from defect_embedding e join defect d on d.id = e.defect_id
                where d.project_id = ? and e.model = ? and d.id <> coalesce(cast(? as bigint), -1)
                order by e.embedding <=> cast(? as vector)
                limit ?""", DefectEmbeddingStore::row,
                vectorLiteral, projectId, model, excludeId, vectorLiteral, limit));
        // relaxed_order may return rows slightly out of order
        rows.sort(Comparator.comparingDouble(SimilarDefectRow::similarity).reversed()
                .thenComparing(SimilarDefectRow::id));
        return rows;
    }

    private static SimilarDefectRow row(ResultSet rs, int i) throws SQLException {
        long dup = rs.getLong(7);
        Long duplicateOf = rs.wasNull() ? null : dup;
        return new SimilarDefectRow(rs.getLong(1), rs.getString(2), DefectStatus.valueOf(rs.getString(3)),
                DefectSeverity.valueOf(rs.getString(4)), DefectPriority.valueOf(rs.getString(5)), rs.getString(6),
                duplicateOf, rs.getDouble(8));
    }

    /** pgvector's text form, e.g. {@code [0.1,-0.2]}. */
    public static String literal(float[] vector) {
        StringBuilder s = new StringBuilder(vector.length * 10).append('[');
        for (int i = 0; i < vector.length; i++) {
            if (i > 0) {
                s.append(',');
            }
            s.append(vector[i]);
        }
        return s.append(']').toString();
    }
}
