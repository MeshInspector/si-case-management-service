ALTER TABLE cases
    ADD COLUMN is_syncing boolean NOT NULL DEFAULT false,
    ADD COLUMN sync_initiated_by_uid UUID,
    ADD COLUMN sync_started_at TIMESTAMP;
