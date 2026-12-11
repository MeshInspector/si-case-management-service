CREATE TABLE case_files
(
    id         BIGSERIAL PRIMARY KEY,
    uid        UUID         NOT NULL UNIQUE DEFAULT gen_random_uuid(),
    key        VARCHAR(255) NOT NULL,
    case_id    BIGINT       NOT NULL,
    status     VARCHAR(16)  NOT NULL        DEFAULT 'PENDING',
    created_at TIMESTAMP    NOT NULL        DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP    NOT NULL        DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_case FOREIGN KEY (case_id)
        REFERENCES cases (id)
        ON DELETE CASCADE
);


CREATE INDEX idx_case_files_key ON case_files (key);
CREATE INDEX idx_case_files_status ON case_files (status);
CREATE UNIQUE INDEX idx_unique_case_files_case_code_and_key ON case_files (case_id, key);
