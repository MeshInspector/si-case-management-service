ALTER TABLE cases ADD COLUMN case_type VARCHAR(64);
CREATE INDEX idx_cases_case_type ON cases (case_type);
