-- M8: results are listed per execution and evidence per result; Postgres does not index foreign keys by itself.
CREATE INDEX idx_result_execution ON result (execution_id, id);
CREATE INDEX idx_result_attachment_result ON result_attachment (result_id);
