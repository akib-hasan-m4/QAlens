package com.qalens.ingest;

import com.qalens.domain.DefectStatus;
import com.qalens.domain.ImportDetails.ProjectResult;
import com.qalens.service.project.ProjectKeys;
import java.sql.Types;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Writes one {@link DatasetProject} in one transaction, with plain batched SQL (tens of thousands of rows per run).
 *
 * <ul>
 *   <li><b>Idempotent.</b> Every row carries a {@code source_ref}; a row whose ref is already in the project is
 *       skipped, never updated, so a re-run creates nothing and cannot undo changes made in QAlens since.</li>
 *   <li><b>Rule 3 stays explainable.</b> An imported defect arrives already in its final state without going through
 *       the workflow. That is recorded as one history entry, "imported as X from Y", by the import account, so
 *       every status in the database is either the start state or accounted for in the history.</li>
 *   <li><b>Duplicates.</b> Defects are inserted first; a DUPLICATE is set afterwards, once its original has an id
 *       (the database requires the link for that status).</li>
 * </ul>
 */
@Component
public class ImportWriter {

    private static final int BATCH = 1000;
    private static final int MAX_KEY_ATTEMPTS = 99;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;

    public ImportWriter(JdbcTemplate jdbc, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.tx = tx;
    }

    public ProjectResult write(long orgId, long ownerId, long importerId, DatasetProject p) {
        return tx.execute(status -> doWrite(orgId, ownerId, importerId, p));
    }

    private ProjectResult doWrite(long orgId, long ownerId, long importerId, DatasetProject p) {
        boolean created = false;
        List<Map<String, Object>> found = jdbc.queryForList(
                "select id, proj_key from project where org_id = ? and source_ref = ?", orgId, p.sourceRef());
        long projectId;
        String key;
        if (found.isEmpty()) {
            Object[] made = createProject(orgId, p);
            projectId = (Long) made[0];
            key = (String) made[1];
            created = true;
        } else {
            projectId = ((Number) found.get(0).get("id")).longValue();
            key = (String) found.get(0).get("proj_key");
        }
        jdbc.update("insert into user_project_role (user_id, project_id, role_id) "
                + "select ?, ?, id from role where name = 'ADMIN' on conflict do nothing", ownerId, projectId);

        int[] defects = defects(projectId, importerId, p.defects());
        int[] pairs = pairs(projectId, p.pairs());
        int[] requirements = requirements(projectId, importerId, p.requirements());
        return new ProjectResult(projectId, key, p.name(), created,
                p.defects().size(), defects[0], defects[1],
                p.requirements().size(), requirements[0], requirements[1],
                defects[2], p.pairs().size(), pairs[0]);
    }

    private Object[] createProject(long orgId, DatasetProject p) {
        String base = ProjectKeys.base(p.name());
        for (int attempt = 1; attempt <= MAX_KEY_ATTEMPTS; attempt++) {
            String key = ProjectKeys.candidate(base, attempt);
            List<Long> ids = jdbc.queryForList("insert into project (org_id, proj_key, name, description, source_ref) "
                    + "values (?, ?, ?, ?, ?) on conflict (org_id, proj_key) do nothing returning id",
                    Long.class, orgId, key, p.name(), p.description(), p.sourceRef());
            if (!ids.isEmpty()) {
                return new Object[] {ids.get(0), key};
            }
        }
        throw new IngestException("No free project key for " + p.name());
    }

    /** Returns {created, skipped, duplicates linked}. */
    private int[] defects(long projectId, long importerId, List<DefectRecord> records) {
        if (records.isEmpty()) {
            return new int[] {0, 0, 0};
        }
        Set<String> existing = new HashSet<>(jdbc.queryForList(
                "select source_ref from defect where project_id = ? and source_ref is not null", String.class,
                projectId));
        List<DefectRecord> fresh = new ArrayList<>();
        for (DefectRecord r : records) {
            if (existing.add(r.sourceRef())) {
                fresh.add(r);
            }
        }
        jdbc.batchUpdate("insert into defect (project_id, title, description, severity, priority, component, status, "
                        + "reporter_id, source_ref, created_at) values (?, ?, ?, ?, ?, ?, ?, ?, ?, coalesce(?, now()))",
                fresh, BATCH, (ps, r) -> {
                    ps.setLong(1, projectId);
                    ps.setString(2, r.title());
                    ps.setString(3, r.description());
                    ps.setString(4, r.severity().name());
                    ps.setString(5, r.priority().name());
                    ps.setString(6, r.component());
                    // DUPLICATE needs its original's id, which may not exist yet: set after all rows are in
                    ps.setString(7, (r.status() == DefectStatus.DUPLICATE ? DefectStatus.NEW : r.status()).name());
                    ps.setLong(8, importerId);
                    ps.setString(9, r.sourceRef());
                    if (r.createdAt() == null) {
                        ps.setNull(10, Types.TIMESTAMP_WITH_TIMEZONE);
                    } else {
                        ps.setObject(10, r.createdAt());
                    }
                });
        Map<String, Long> ids = ids("defect", projectId);

        List<Object[]> links = new ArrayList<>();
        List<Object[]> history = new ArrayList<>();
        for (DefectRecord r : fresh) {
            Long id = ids.get(r.sourceRef());
            DefectStatus status = r.status();
            if (status == DefectStatus.DUPLICATE) {
                Long original = ids.get(r.duplicateOfRef());
                if (original == null || original.equals(id)) {
                    status = DefectStatus.REJECTED;
                    jdbc.update("update defect set status = ? where id = ?", status.name(), id);
                } else {
                    links.add(new Object[] {original, id});
                }
            }
            if (status != DefectStatus.NEW) {
                history.add(new Object[] {id, status.name(), "Imported as " + status.label() + " from "
                        + r.sourceRef() + (r.sourceLabels() == null ? "" : " (" + r.sourceLabels() + ")"),
                        importerId});
            }
        }
        jdbc.batchUpdate("update defect set status = 'DUPLICATE', duplicate_of_id = ? where id = ?", links);
        jdbc.batchUpdate("insert into defect_transition (defect_id, from_status, to_status, comment, changed_by) "
                + "values (?, 'NEW', ?, ?, ?)", history);
        return new int[] {fresh.size(), records.size() - fresh.size(), links.size()};
    }

    /** Returns {stored}. Pairs naming a defect that is not in the project are left out. */
    private int[] pairs(long projectId, List<DuplicatePair> pairs) {
        if (pairs.isEmpty()) {
            return new int[] {0};
        }
        Map<String, Long> ids = ids("defect", projectId);
        List<Object[]> rows = new ArrayList<>();
        for (DuplicatePair pair : pairs) {
            Long dup = ids.get(pair.defectRef());
            Long original = ids.get(pair.originalRef());
            if (dup != null && original != null && !dup.equals(original)) {
                rows.add(new Object[] {dup, original, pair.split().name()});
            }
        }
        // ground truth, not user data: a corrected split in the source replaces the stored one
        jdbc.batchUpdate("insert into dataset_duplicate_pair (defect_id, original_id, split) values (?, ?, ?) "
                + "on conflict (defect_id, original_id) do update set split = excluded.split", rows);
        return new int[] {rows.size()};
    }

    /** Returns {created, skipped}. */
    private int[] requirements(long projectId, long importerId, List<RequirementRecord> records) {
        if (records.isEmpty()) {
            return new int[] {0, 0};
        }
        Set<String> existing = new HashSet<>(jdbc.queryForList(
                "select source_ref from requirement where project_id = ? and source_ref is not null", String.class,
                projectId));
        List<RequirementRecord> fresh = records.stream().filter(r -> existing.add(r.sourceRef())).toList();
        jdbc.batchUpdate("insert into requirement (project_id, ext_key, title, body, status, priority, created_by, "
                        + "source_ref) values (?, ?, ?, ?, 'APPROVED', 'MEDIUM', ?, ?)",
                fresh, BATCH, (ps, r) -> {
                    ps.setLong(1, projectId);
                    ps.setString(2, r.extKey());
                    ps.setString(3, r.title());
                    ps.setString(4, r.body());
                    ps.setLong(5, importerId);
                    ps.setString(6, r.sourceRef());
                });
        return new int[] {fresh.size(), records.size() - fresh.size()};
    }

    private Map<String, Long> ids(String table, long projectId) {
        Map<String, Long> ids = new HashMap<>();
        jdbc.query("select source_ref, id from " + table + " where project_id = ? and source_ref is not null",
                rs -> {
                    ids.put(rs.getString(1), rs.getLong(2));
                }, projectId);
        return ids;
    }
}
