package com.qalens.repository;

import com.qalens.domain.TestExecution;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Reached only with a run id the service has already loaded within an authorized project. */
public interface TestExecutionRepository extends JpaRepository<TestExecution, Long> {

    List<TestExecution> findByRunIdAndIdIn(Long runId, Collection<Long> ids);

    /** Shared select for board rows: each execution at its frozen version, never the case's current one. */
    String ROW_SELECT = "select e.id as executionId, e.caseId as caseId, e.caseVersionId as caseVersionId, "
            + "v.versionNo as versionNo, v.title as title, v.priority as priority, e.status as status, "
            + "e.assigneeId as assigneeId, u.displayName as assigneeName "
            + "from TestExecution e join TestCaseVersion v on v.id = e.caseVersionId "
            + "left join AppUser u on u.id = e.assigneeId ";

    /** The board rows in scheduling order. */
    @Query(ROW_SELECT + "where e.runId = :runId order by e.id")
    List<ExecutionRow> findRows(@Param("runId") Long runId);

    @Query(ROW_SELECT + "where e.runId = :runId and e.id = :id")
    Optional<ExecutionRow> findRow(@Param("runId") Long runId, @Param("id") Long id);

    @Query("select e.runId as runId, e.status as status, count(e) as total from TestExecution e "
            + "where e.runId in :runIds group by e.runId, e.status")
    List<ExecutionStatusCount> countByStatus(@Param("runIds") Collection<Long> runIds);
}
