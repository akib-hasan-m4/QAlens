package com.qalens.service.ai;

import com.qalens.ai.AiModels;
import com.qalens.domain.OrgAiSetting;
import com.qalens.repository.AppUserRepository;
import com.qalens.repository.DefectEmbeddingStore;
import com.qalens.repository.OrgAiSettingRepository;
import com.qalens.security.ProjectAccess;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Organisation AI switches. Only an organisation admin reads the page or flips a switch; everyone's requests read
 * their own organisation's setting. AI triage is off until an admin turns it on.
 */
@Service
public class AiSettingsService {

    private final OrgAiSettingRepository settings;
    private final AppUserRepository users;
    private final DefectEmbeddingStore embeddings;
    private final JdbcTemplate jdbc;
    private final AiModels models;
    private final double duplicateThreshold;

    public AiSettingsService(OrgAiSettingRepository settings, AppUserRepository users, DefectEmbeddingStore embeddings,
                             JdbcTemplate jdbc, AiModels models,
                             @Value("${qalens.duplicates.min-similarity:0.78}") double duplicateThreshold) {
        this.settings = settings;
        this.users = users;
        this.embeddings = embeddings;
        this.jdbc = jdbc;
        this.models = models;
        this.duplicateThreshold = duplicateThreshold;
    }

    /** Whether triage suggestions in the caller's organisation ask the decision model. */
    @Transactional(readOnly = true)
    public boolean triageAiEnabled() {
        return settings.findByOrgId(ProjectAccess.currentUser().getOrgId())
                .map(OrgAiSetting::isTriageAiEnabled).orElse(false);
    }

    @PreAuthorize("@orgAccess.isAdmin()")
    @Transactional(readOnly = true)
    public AiSettingsView view() {
        Long orgId = ProjectAccess.currentUser().getOrgId();
        OrgAiSetting s = settings.findByOrgId(orgId).orElse(null);
        String by = s == null || s.getUpdatedBy() == null ? null
                : users.findDisplayNameById(s.getUpdatedBy()).orElse(null);
        Long defects = jdbc.queryForObject("select count(*) from defect d join project p on p.id = d.project_id "
                + "where p.org_id = ?", Long.class, orgId);
        return new AiSettingsView(s != null && s.isTriageAiEnabled(), by, s == null ? null : s.getUpdatedAt(),
                models.chatModel(), models.embeddingModel(), models.decisionModel(), models.decisionOnCpu(),
                duplicateThreshold, embeddings.count(orgId, models.embeddingModel()), defects == null ? 0 : defects);
    }

    @PreAuthorize("@orgAccess.isAdmin()")
    @Transactional
    public void setTriageAi(boolean enabled) {
        var me = ProjectAccess.currentUser();
        OrgAiSetting s = settings.findByOrgId(me.getOrgId()).orElseGet(() -> new OrgAiSetting(me.getOrgId()));
        s.setTriageAi(enabled, me.getId());
        settings.save(s);
    }
}
