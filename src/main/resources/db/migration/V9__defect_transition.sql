-- M9: the status history of each defect (who moved it, when and why), plus indexes for the defect list,
-- duplicate lookups and result links.
CREATE TABLE defect_transition (
    id          BIGSERIAL PRIMARY KEY,
    defect_id   BIGINT NOT NULL REFERENCES defect(id),
    from_status VARCHAR(20) NOT NULL,
    to_status   VARCHAR(20) NOT NULL,
    comment     TEXT,
    changed_by  BIGINT NOT NULL REFERENCES app_user(id),
    changed_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_defect_transition_defect ON defect_transition (defect_id, id);
CREATE INDEX idx_defect_project_status ON defect (project_id, status);
CREATE INDEX idx_defect_duplicate_of ON defect (duplicate_of_id) WHERE duplicate_of_id IS NOT NULL;
CREATE INDEX idx_result_defect_defect ON result_defect (defect_id);

-- Values the application uses; a second line of defence next to the enums.
ALTER TABLE defect ADD CONSTRAINT defect_status_check
    CHECK (status IN ('NEW','TRIAGED','IN_PROGRESS','RESOLVED','VERIFIED','CLOSED','REJECTED','DUPLICATE'));
ALTER TABLE defect ADD CONSTRAINT defect_severity_check CHECK (severity IN ('LOW','MEDIUM','HIGH','CRITICAL'));
ALTER TABLE defect ADD CONSTRAINT defect_priority_check CHECK (priority IN ('LOW','MEDIUM','HIGH','URGENT'));
ALTER TABLE defect ADD CONSTRAINT defect_not_own_duplicate CHECK (duplicate_of_id IS NULL OR duplicate_of_id <> id);
