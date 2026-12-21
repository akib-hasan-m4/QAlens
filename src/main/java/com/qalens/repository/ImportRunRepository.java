package com.qalens.repository;

import com.qalens.domain.ImportRun;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** Tenant-scoped: always look runs up with the organisation. */
public interface ImportRunRepository extends JpaRepository<ImportRun, Long> {

    List<ImportRun> findTop50ByOrgIdOrderByIdDesc(Long orgId);
}
