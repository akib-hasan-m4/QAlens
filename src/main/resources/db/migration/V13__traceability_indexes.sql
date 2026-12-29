-- M2: the traceability matrix reads requirements by project, and links and executions by case. Postgres does not
-- index foreign keys by itself; the link table's primary key only helps lookups that start from a requirement.
CREATE INDEX idx_requirement_project ON requirement (project_id, id);
CREATE INDEX idx_requirement_test_case_case ON requirement_test_case (test_case_id);
CREATE INDEX idx_test_execution_case ON test_execution (case_id);
CREATE INDEX idx_test_run_project ON test_run (project_id);
