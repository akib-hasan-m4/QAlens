package com.qalens.repository;

import com.qalens.domain.Milestone;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Project-scoped: every lookup carries the project id, which the service has already authorized. */
public interface MilestoneRepository extends JpaRepository<Milestone, Long> {

    Optional<Milestone> findByIdAndProjectId(Long id, Long projectId);

    /** Open milestones first, then by due date (undated last), then by id. */
    List<Milestone> findByProjectIdOrderByCompletedAscDueDateAscIdAsc(Long projectId);
}
