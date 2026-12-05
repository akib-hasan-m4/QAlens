package com.qalens.repository;

import com.qalens.domain.TestResult;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Reached only with an execution or run id the service has already loaded within an authorized project. */
public interface TestResultRepository extends JpaRepository<TestResult, Long> {

    Optional<TestResult> findByIdAndExecutionId(Long id, Long executionId);

    String ROW_SELECT = "select r.id as resultId, r.executionId as executionId, e.caseId as caseId, "
            + "v.title as title, r.outcome as outcome, r.comment as comment, r.elapsedMs as elapsedMs, "
            + "u.displayName as executedByName, r.executedAt as executedAt "
            + "from TestResult r join TestExecution e on e.id = r.executionId "
            + "join TestCaseVersion v on v.id = e.caseVersionId "
            + "left join AppUser u on u.id = r.executedBy ";

    /** Every attempt at one execution, newest first. */
    @Query(ROW_SELECT + "where r.executionId = :executionId order by r.id desc")
    List<ResultRow> findRows(@Param("executionId") Long executionId);

    /** The latest results anywhere in a run, newest first. */
    @Query(ROW_SELECT + "where e.runId = :runId order by r.id desc")
    List<ResultRow> findRecentInRun(@Param("runId") Long runId, Pageable page);

    @Query("select count(r) from TestResult r join TestExecution e on e.id = r.executionId where e.runId = :runId")
    long countInRun(@Param("runId") Long runId);

    @Query("select coalesce(sum(r.elapsedMs), 0) from TestResult r join TestExecution e on e.id = r.executionId "
            + "where e.runId = :runId")
    long sumElapsedInRun(@Param("runId") Long runId);
}
