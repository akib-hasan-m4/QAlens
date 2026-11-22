-- Cases selected into a plan. The plan references cases, not versions: the version is frozen later, when a run is
-- created from the plan and each execution copies the case's current_version_id.
CREATE TABLE test_plan_case (
    plan_id  BIGINT NOT NULL REFERENCES test_plan(id),
    case_id  BIGINT NOT NULL REFERENCES test_case(id),
    position INT    NOT NULL,
    PRIMARY KEY (plan_id, case_id)
);

CREATE INDEX test_plan_case_case_idx ON test_plan_case (case_id);
CREATE INDEX test_plan_project_idx ON test_plan (project_id);
CREATE INDEX test_plan_milestone_idx ON test_plan (milestone_id);
CREATE INDEX milestone_project_idx ON milestone (project_id);
