package com.qalens.repository;

import com.qalens.domain.TestRun;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Project-scoped: every lookup carries the project id, which the service has already authorized. */
public interface TestRunRepository extends JpaRepository<TestRun, Long> {

    Optional<TestRun> findByIdAndProjectId(Long id, Long projectId);

    List<TestRun> findByProjectIdOrderByIdDesc(Long projectId);

    List<TestRun> findByProjectIdAndPlanIdInOrderByIdDesc(Long projectId, Collection<Long> planIds);
}
