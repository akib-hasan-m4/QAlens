package com.qalens.repository;

import com.qalens.domain.DefectTransition;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Reached only with a defect id the service has already loaded within an authorized project. */
public interface DefectTransitionRepository extends JpaRepository<DefectTransition, Long> {

    @Query("select t.fromStatus as fromStatus, t.toStatus as toStatus, t.comment as comment, "
            + "u.displayName as changedByName, t.changedAt as changedAt from DefectTransition t "
            + "left join AppUser u on u.id = t.changedBy where t.defectId = :defectId order by t.id")
    List<DefectTransitionRow> findHistory(@Param("defectId") Long defectId);
}
