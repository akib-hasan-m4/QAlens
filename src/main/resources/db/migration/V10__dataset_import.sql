-- M10: importing public datasets (GitBugs, the Eclipse/Mozilla defect dataset, PURE).
--
-- source_ref names the row an imported entity came from, e.g. 'gitbugs:spark:13512345'. It is unique per project
-- (per organisation for projects), which is what makes a re-run of the same import create nothing new. It is kept
-- apart from defect.external_ref and requirement.ext_key, which users type themselves and need not be unique.
ALTER TABLE project ADD COLUMN source_ref VARCHAR(120);
CREATE UNIQUE INDEX uq_project_source_ref ON project (org_id, source_ref) WHERE source_ref IS NOT NULL;

ALTER TABLE defect ADD COLUMN source_ref VARCHAR(120);
CREATE UNIQUE INDEX uq_defect_source_ref ON defect (project_id, source_ref) WHERE source_ref IS NOT NULL;

ALTER TABLE requirement ADD COLUMN source_ref VARCHAR(120);
CREATE UNIQUE INDEX uq_requirement_source_ref ON requirement (project_id, source_ref) WHERE source_ref IS NOT NULL;

-- One row per import run, for reconciliation: what was read, what was created, what was skipped and why.
CREATE TABLE import_run (
    id          BIGSERIAL PRIMARY KEY,
    org_id      BIGINT NOT NULL REFERENCES organization(id),
    source      VARCHAR(30) NOT NULL,
    location    TEXT NOT NULL,
    started_by  BIGINT REFERENCES app_user(id),
    status      VARCHAR(10) NOT NULL DEFAULT 'RUNNING' CHECK (status IN ('RUNNING','SUCCEEDED','FAILED')),
    rows_read   INT NOT NULL DEFAULT 0,
    created     INT NOT NULL DEFAULT 0,
    skipped     INT NOT NULL DEFAULT 0,
    rejected    INT NOT NULL DEFAULT 0,
    details     JSONB,
    error       TEXT,
    started_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    finished_at TIMESTAMPTZ
);

CREATE INDEX idx_import_run_org ON import_run (org_id, id DESC);

-- Ground truth for evaluating duplicate detection (spec section 10): known duplicate pairs from a dataset and the
-- split each belongs to. Calibration uses TRAIN, reported metrics use TEST, and the two never mix. This is kept
-- separate from defect.duplicate_of_id, which records only what the source tracker itself marked as a duplicate.
CREATE TABLE dataset_duplicate_pair (
    defect_id   BIGINT NOT NULL REFERENCES defect(id),
    original_id BIGINT NOT NULL REFERENCES defect(id),
    split       VARCHAR(5) NOT NULL CHECK (split IN ('TRAIN','TEST')),
    PRIMARY KEY (defect_id, original_id),
    CHECK (defect_id <> original_id)
);

CREATE INDEX idx_dataset_pair_split ON dataset_duplicate_pair (split);
