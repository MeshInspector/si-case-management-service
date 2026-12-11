CREATE TABLE case_tags (
    id              BIGSERIAL PRIMARY KEY,
    case_id         BIGINT      NOT NULL,
    name_text       TEXT        NOT NULL,
    value_text      TEXT        NOT NULL,
    is_hidden       BOOLEAN     NOT NULL DEFAULT FALSE,
    created_at      TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by_uid  UUID        NOT NULL,

    CONSTRAINT fk_case_tags_case FOREIGN KEY (case_id)
        REFERENCES cases (id)
        ON DELETE CASCADE,
    CONSTRAINT uq_case_tags_case_name UNIQUE (case_id, name_text)
);

ALTER TABLE pending_s3_deletion
    ADD COLUMN region TEXT;
