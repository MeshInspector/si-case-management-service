CREATE INDEX IF NOT EXISTS idx_cases_syncing_by ON cases (sync_initiated_by_uid) WHERE is_syncing;
