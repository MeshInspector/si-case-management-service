CREATE TABLE case_comments
(
    id                  BIGSERIAL       PRIMARY KEY,
    uid                 UUID            NOT NULL UNIQUE DEFAULT gen_random_uuid(),
    case_id             BIGINT          NOT NULL,
    created_at          TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by_uid      UUID            NOT NULL,
    content             TEXT            NOT NULL,

    CONSTRAINT fk_case FOREIGN KEY (case_id) REFERENCES cases (id) ON DELETE CASCADE
);

CREATE INDEX idx_case_comments_case_id ON case_comments (case_id);