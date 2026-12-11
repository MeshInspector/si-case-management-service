CREATE TABLE pending_s3_deletion
(
    id         BIGSERIAL PRIMARY KEY,
    s3_key     VARCHAR(512) NOT NULL,
    created_at TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_pending_s3_deletion_created ON pending_s3_deletion (created_at);
