package com.qalens.repository;

import com.qalens.domain.OrgAiSetting;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Keyed by organisation: callers pass the signed-in user's own organisation. */
public interface OrgAiSettingRepository extends JpaRepository<OrgAiSetting, Long> {

    Optional<OrgAiSetting> findByOrgId(Long orgId);
}
