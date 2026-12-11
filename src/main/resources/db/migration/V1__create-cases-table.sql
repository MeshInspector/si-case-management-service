CREATE TABLE cases
(
    id           BIGSERIAL PRIMARY KEY,
    code         VARCHAR(16) NOT NULL UNIQUE,
    reference_id VARCHAR(255),
    is_locked    BOOLEAN     NOT NULL DEFAULT FALSE,
    locked_at    TIMESTAMPTZ          DEFAULT NULL,
    locked_by    VARCHAR(255)         DEFAULT NULL,
    doctor       VARCHAR(255),
    patient      VARCHAR(255),
    created_at   TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at   TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP
);


CREATE INDEX idx_cases_reference_id ON cases (reference_id);
CREATE INDEX idx_cases_locked_by ON cases (locked_by);
