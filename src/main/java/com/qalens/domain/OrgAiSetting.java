package com.qalens.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.Objects;

/** An organisation's AI switches. Only an organisation admin changes them; a missing row means AI is off. */
@Entity
@Table(name = "org_ai_setting")
public class OrgAiSetting {

    @Id
    @Column(name = "org_id")
    private Long orgId;

    @Column(name = "triage_ai_enabled", nullable = false)
    private boolean triageAiEnabled;

    @Column(name = "updated_by")
    private Long updatedBy;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    protected OrgAiSetting() {
    }

    public OrgAiSetting(Long orgId) {
        this.orgId = Objects.requireNonNull(orgId);
        this.updatedAt = OffsetDateTime.now();
    }

    public void setTriageAi(boolean enabled, Long by) {
        this.triageAiEnabled = enabled;
        this.updatedBy = by;
        this.updatedAt = OffsetDateTime.now();
    }

    public Long getOrgId() {
        return orgId;
    }

    public boolean isTriageAiEnabled() {
        return triageAiEnabled;
    }

    public Long getUpdatedBy() {
        return updatedBy;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }
}
