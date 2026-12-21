package com.qalens.repository;

import com.qalens.domain.Defect;
import com.qalens.domain.DefectStatus;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Every finder takes the project, which the service has already authorized. */
public interface DefectRepository extends JpaRepository<Defect, Long> {

    Optional<Defect> findByIdAndProjectId(Long id, Long projectId);

    /** The same, locked for the rest of the transaction, so two people cannot move one defect at once. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from Defect d where d.id = :id and d.projectId = :projectId")
    Optional<Defect> findForUpdate(@Param("id") Long id, @Param("projectId") Long projectId);

    String ROW_SELECT = "select d.id as id, d.title as title, d.severity as severity, d.priority as priority, "
            + "d.component as component, d.status as status, d.assigneeId as assigneeId, "
            + "a.displayName as assigneeName, r.displayName as reporterName, d.createdAt as createdAt "
            + "from Defect d left join AppUser a on a.id = d.assigneeId left join AppUser r on r.id = d.reporterId ";

    /**
     * The defect list. {@code pattern} is an escaped LIKE pattern ({@code %} for no search); with
     * {@code onlyAssignee} false the assignee is ignored.
     */
    @Query(ROW_SELECT + "where d.projectId = :projectId and d.status in :statuses "
            + "and (lower(d.title) like lower(:pattern) escape '\\' "
            + "or lower(coalesce(d.component, '')) like lower(:pattern) escape '\\') "
            + "and (:onlyAssignee = false or d.assigneeId = :assigneeId) order by d.id desc")
    List<DefectRow> search(@Param("projectId") Long projectId, @Param("statuses") Collection<DefectStatus> statuses,
                           @Param("pattern") String pattern, @Param("onlyAssignee") boolean onlyAssignee,
                           @Param("assigneeId") Long assigneeId, Pageable page);

    @Query(ROW_SELECT + "where d.projectId = :projectId and d.duplicateOfId = :id order by d.id")
    List<DefectRow> findDuplicatesOf(@Param("projectId") Long projectId, @Param("id") Long id);

    /** Open defects to offer when linking a result, newest first. */
    @Query(ROW_SELECT + "where d.projectId = :projectId and d.status in :statuses order by d.id desc")
    List<DefectRow> findInStatuses(@Param("projectId") Long projectId,
                                   @Param("statuses") Collection<DefectStatus> statuses, Pageable page);
}
