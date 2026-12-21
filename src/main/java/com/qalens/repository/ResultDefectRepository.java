package com.qalens.repository;

import com.qalens.domain.ResultDefect;
import com.qalens.domain.ResultDefectId;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Reached only with result and defect ids the service has already loaded within an authorized project. */
public interface ResultDefectRepository extends JpaRepository<ResultDefect, ResultDefectId> {

    boolean existsByIdResultIdAndIdDefectId(Long resultId, Long defectId);

    @Modifying
    @Query("delete from ResultDefect l where l.id.resultId = :resultId and l.id.defectId = :defectId")
    int deleteLink(@Param("resultId") Long resultId, @Param("defectId") Long defectId);

    /** The defects linked to each of these results. */
    @Query("select l.id.resultId as resultId, d.id as defectId, d.title as title, d.status as status "
            + "from ResultDefect l join Defect d on d.id = l.id.defectId "
            + "where l.id.resultId in :resultIds and d.projectId = :projectId order by d.id")
    List<LinkedDefectRow> findDefectsOf(@Param("projectId") Long projectId,
                                        @Param("resultIds") Collection<Long> resultIds);

    /** The results a defect is linked to, with where they were recorded; newest first. */
    @Query("select r.id as resultId, r.outcome as outcome, r.comment as comment, r.executedAt as executedAt, "
            + "t.id as runId, t.name as runName, t.buildRef as buildRef, e.id as executionId, e.caseId as caseId, e.caseVersionId as caseVersionId, "
            + "v.versionNo as versionNo, v.title as caseTitle "
            + "from ResultDefect l join TestResult r on r.id = l.id.resultId "
            + "join TestExecution e on e.id = r.executionId join TestRun t on t.id = e.runId "
            + "join TestCaseVersion v on v.id = e.caseVersionId "
            + "where l.id.defectId = :defectId and t.projectId = :projectId order by r.id desc")
    List<ResultContextRow> findResultsOf(@Param("projectId") Long projectId, @Param("defectId") Long defectId);

    /** One result with where it was recorded, found only within the project. */
    @Query("select r.id as resultId, r.outcome as outcome, r.comment as comment, r.executedAt as executedAt, "
            + "t.id as runId, t.name as runName, t.buildRef as buildRef, e.id as executionId, e.caseId as caseId, e.caseVersionId as caseVersionId, "
            + "v.versionNo as versionNo, v.title as caseTitle "
            + "from TestResult r join TestExecution e on e.id = r.executionId join TestRun t on t.id = e.runId "
            + "join TestCaseVersion v on v.id = e.caseVersionId "
            + "where r.id = :resultId and t.projectId = :projectId")
    Optional<ResultContextRow> findResult(@Param("projectId") Long projectId,
                                                    @Param("resultId") Long resultId);
}
