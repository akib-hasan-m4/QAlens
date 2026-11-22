package com.qalens.repository;

import com.qalens.domain.PlanCase;
import com.qalens.domain.PlanCaseId;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Reached only with a plan id the service has already loaded within an authorized project. */
public interface PlanCaseRepository extends JpaRepository<PlanCase, PlanCaseId> {

    List<PlanCase> findByIdPlanIdOrderByPositionAsc(Long planId);

    @Query("select count(pc) from PlanCase pc where pc.id.planId = :planId")
    long countInPlan(@Param("planId") Long planId);

    /** Bulk delete, run immediately, so re-inserting the same (plan, case) keys in the same transaction is safe. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from PlanCase pc where pc.id.planId = :planId")
    void clearPlan(@Param("planId") Long planId);
}
