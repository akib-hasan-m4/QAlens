package com.qalens.repository;

import com.qalens.domain.TestPlan;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Project-scoped: every lookup carries the project id, which the service has already authorized. */
public interface TestPlanRepository extends JpaRepository<TestPlan, Long> {

    Optional<TestPlan> findByIdAndProjectId(Long id, Long projectId);

    List<TestPlan> findByProjectIdOrderByIdDesc(Long projectId);

    List<TestPlan> findByProjectIdAndMilestoneIdOrderByIdAsc(Long projectId, Long milestoneId);
}
