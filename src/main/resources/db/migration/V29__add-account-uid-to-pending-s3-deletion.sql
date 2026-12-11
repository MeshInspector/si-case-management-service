ALTER TABLE pending_s3_deletion
    ADD COLUMN account_uid UUID;

CREATE INDEX idx_pending_s3_deletion_account ON pending_s3_deletion (account_uid);
