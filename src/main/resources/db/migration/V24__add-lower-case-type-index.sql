DROP INDEX IF EXISTS idx_cases_case_type;
CREATE INDEX idx_cases_case_type_lower ON cases (LOWER(case_type));
