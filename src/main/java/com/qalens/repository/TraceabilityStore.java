package com.qalens.repository;

import com.qalens.domain.CoverageStatus;
import com.qalens.domain.ExecutionStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Requirement coverage, worked out in SQL. A case's latest result is its newest recorded result in any run of the
 * project, so joining a new run does not reset it. A requirement takes the worst of its cases. Every query takes the
 * project, which the caller has already authorized.
 */
@Repository
public class TraceabilityStore {

    /** Which requirements to list. */
    public enum Show { ALL, GAPS, FAILING }

    /** {@code worst} ranks failed, blocked, untested, skipped, passed from 5 down to 1; 0 means no cases. */
    private static final String COVERAGE = """
            with recorded as (
                select e.case_id, r.id, r.outcome
                from result r join test_execution e on e.id = r.execution_id join test_run t on t.id = e.run_id
                where t.project_id = :projectId),
            latest as (
                select distinct on (case_id) case_id, outcome from recorded order by case_id, id desc),
            passed as (
                select distinct case_id from recorded where outcome = 'PASS'),
            coverage as (
                select q.id, q.ext_key, q.title, count(l.test_case_id) as cases, count(p.case_id) as ever_passed,
                       max(case when l.test_case_id is null then 0
                                when n.outcome = 'FAIL' then 5
                                when n.outcome = 'BLOCKED' then 4
                                when n.outcome is null then 3
                                when n.outcome = 'SKIPPED' then 2
                                else 1 end) as worst
                from requirement q
                left join requirement_test_case l on l.requirement_id = q.id
                left join latest n on n.case_id = l.test_case_id
                left join passed p on p.case_id = l.test_case_id
                where q.project_id = :projectId and (:deprecated or q.status <> 'DEPRECATED')
                group by q.id)
            """;

    private static final String MATCHES = """
             from coverage
            where (:show = 'ALL' or (:show = 'GAPS' and ever_passed = 0) or (:show = 'FAILING' and worst = 5))
              and (lower(title) like lower(:pattern) escape '\\'
                   or lower(coalesce(ext_key, '')) like lower(:pattern) escape '\\')""";

    private final NamedParameterJdbcTemplate jdbc;

    public TraceabilityStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Counts over the whole project, whatever the list is filtered to. */
    @Transactional(readOnly = true)
    public CoverageTotals totals(Long projectId, boolean deprecated) {
        return jdbc.queryForObject(COVERAGE + """
                select count(*), count(*) filter (where ever_passed > 0), count(*) filter (where worst = 5)
                from coverage""", params(projectId, deprecated),
                (rs, i) -> new CoverageTotals(rs.getInt(1), rs.getInt(2), rs.getInt(3)));
    }

    /** {@code pattern} must come from {@code LikeEscaper.contains}; backslash is the escape character. */
    @Transactional(readOnly = true)
    public int count(Long projectId, boolean deprecated, Show show, String pattern) {
        Integer n = jdbc.queryForObject(COVERAGE + "select count(*)" + MATCHES,
                params(projectId, deprecated).addValue("show", show.name()).addValue("pattern", pattern),
                Integer.class);
        return n == null ? 0 : n;
    }

    /** One page of requirements, oldest first, as they were written. */
    @Transactional(readOnly = true)
    public List<CoverageRow> page(Long projectId, boolean deprecated, Show show, String pattern, int limit,
                                  int offset) {
        return jdbc.query(COVERAGE + "select id, ext_key, title, cases, ever_passed, worst" + MATCHES
                        + " order by id limit :limit offset :offset",
                params(projectId, deprecated).addValue("show", show.name()).addValue("pattern", pattern)
                        .addValue("limit", limit).addValue("offset", offset),
                (rs, i) -> new CoverageRow(rs.getLong("id"), rs.getString("ext_key"), rs.getString("title"),
                        rs.getInt("cases"), ranked(rs.getInt("worst")),
                        CoverageStatus.of(rs.getInt("cases"), rs.getInt("ever_passed"))));
    }

    /** The coverage of one requirement, deprecated or not; empty when it is not in the project. */
    @Transactional(readOnly = true)
    public Optional<CoverageStatus> status(Long projectId, Long requirementId) {
        return jdbc.query(COVERAGE + "select cases, ever_passed from coverage where id = :id",
                params(projectId, true).addValue("id", requirementId),
                (rs, i) -> CoverageStatus.of(rs.getInt(1), rs.getInt(2))).stream().findFirst();
    }

    /** The cases linked to these requirements, each with its latest result. */
    @Transactional(readOnly = true)
    public List<TracedCaseRow> cases(Long projectId, List<Long> requirementIds) {
        if (requirementIds.isEmpty()) {
            return List.of();
        }
        return jdbc.query("""
                select l.requirement_id, c.id as case_id, v.title, v.version_no as current_version, n.*
                from requirement_test_case l
                join requirement q on q.id = l.requirement_id
                join test_case c on c.id = l.test_case_id
                join test_case_version v on v.id = c.current_version_id
                left join lateral (
                    select r.outcome, tv.version_no as tested_version, e.id as execution_id, t.id as run_id,
                           t.name as run_name, r.executed_at
                    from test_execution e join result r on r.execution_id = e.id join test_run t on t.id = e.run_id
                    join test_case_version tv on tv.id = e.case_version_id
                    where e.case_id = c.id and t.project_id = q.project_id
                    order by r.id desc limit 1) n on true
                where q.project_id = :projectId and l.requirement_id in (:ids)
                order by l.requirement_id, c.id""",
                new MapSqlParameterSource("projectId", projectId).addValue("ids", requirementIds),
                TraceabilityStore::tracedCase);
    }

    private static MapSqlParameterSource params(Long projectId, boolean deprecated) {
        return new MapSqlParameterSource("projectId", projectId).addValue("deprecated", deprecated);
    }

    private static TracedCaseRow tracedCase(ResultSet rs, int i) throws SQLException {
        String outcome = rs.getString("outcome");
        OffsetDateTime at = rs.getObject("executed_at", OffsetDateTime.class);
        return new TracedCaseRow(rs.getLong("requirement_id"), rs.getLong("case_id"), rs.getString("title"),
                rs.getInt("current_version"),
                outcome == null ? ExecutionStatus.UNTESTED : ExecutionStatus.valueOf(outcome),
                rs.getObject("tested_version", Integer.class), rs.getObject("execution_id", Long.class),
                rs.getObject("run_id", Long.class), rs.getString("run_name"),
                // the driver returns UTC; pages show the server's local time
                at == null ? null : at.atZoneSameInstant(ZoneId.systemDefault()).toOffsetDateTime());
    }

    private static ExecutionStatus ranked(int worst) {
        return switch (worst) {
            case 5 -> ExecutionStatus.FAIL;
            case 4 -> ExecutionStatus.BLOCKED;
            case 3 -> ExecutionStatus.UNTESTED;
            case 2 -> ExecutionStatus.SKIPPED;
            case 1 -> ExecutionStatus.PASS;
            default -> null;
        };
    }
}
