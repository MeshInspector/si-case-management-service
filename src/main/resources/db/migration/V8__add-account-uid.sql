ALTER TABLE cases ADD COLUMN account_uid UUID;
CREATE INDEX idx_cases_account_uid ON cases (account_uid);
