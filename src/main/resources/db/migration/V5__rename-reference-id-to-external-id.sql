ALTER TABLE cases RENAME COLUMN reference_id TO external_id;

DROP INDEX IF EXISTS idx_cases_reference_id;
CREATE INDEX idx_cases_external_id ON cases (external_id);
