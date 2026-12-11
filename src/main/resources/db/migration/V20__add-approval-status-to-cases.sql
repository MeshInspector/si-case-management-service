ALTER TABLE cases ADD COLUMN approval_status VARCHAR(64);
CREATE INDEX idx_cases_approval_status ON cases (approval_status);
