ALTER TABLE cases
    ADD COLUMN original_case_id BIGINT NULL REFERENCES cases (id) ON DELETE SET NULL;

CREATE INDEX idx_cases_original_case_id ON cases (original_case_id);
