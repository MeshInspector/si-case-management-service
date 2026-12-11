CREATE TABLE comment_tags (
    id              BIGSERIAL PRIMARY KEY,
    comment_id      BIGINT      NOT NULL,
    name_text       TEXT        NOT NULL,
    value_text      TEXT        NOT NULL,
    is_removable    BOOLEAN     NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by_uid  UUID        NOT NULL,

    CONSTRAINT fk_case FOREIGN KEY (comment_id)
        REFERENCES case_comments (id)
        ON DELETE CASCADE
);