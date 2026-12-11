ALTER TABLE cases ADD COLUMN status VARCHAR(64);
CREATE INDEX idx_cases_status ON cases (status);
