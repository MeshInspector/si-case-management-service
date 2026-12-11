CREATE INDEX idx_case_access_case_id ON case_access (case_id);

CREATE INDEX idx_cases_account_uid_updated_at ON cases (account_uid, updated_at DESC);
