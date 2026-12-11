ALTER TABLE cases ADD COLUMN case_name TEXT;
CREATE INDEX idx_cases_case_name ON cases (case_name);