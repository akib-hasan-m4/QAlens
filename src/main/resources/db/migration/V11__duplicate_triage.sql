-- M11: duplicate detection and triage suggestions.

-- Which text an embedding was made from, so an edit that changes nothing is not embedded again.
ALTER TABLE defect_embedding ADD COLUMN text_hash CHAR(64);

-- Defect lists, vote neighbours and the embedding job all filter by project; with imported datasets a project holds
-- tens of thousands of defects.
CREATE INDEX idx_defect_project ON defect (project_id, id);

-- Per-organisation AI switches, set by an organisation admin. A missing row means the defaults (AI off).
CREATE TABLE org_ai_setting (
    org_id            BIGINT PRIMARY KEY REFERENCES organization(id),
    triage_ai_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    updated_by        BIGINT REFERENCES app_user(id),
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT now()
);
