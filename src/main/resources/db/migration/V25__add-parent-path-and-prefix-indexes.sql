ALTER TABLE case_files
    ADD COLUMN parent_path text
    GENERATED ALWAYS AS (coalesce(substring(key from '^(.*/)'), '')) STORED;

-- Hot path: list a folder's immediate files by equality.
CREATE INDEX idx_case_files_case_parent ON case_files (case_id, parent_path);

-- Subtree prefix scans (subfolder enumeration + status, delete, zip).
-- text_pattern_ops is required: in a UTF-8 collation the default opclass cannot
-- derive a prefix range for `key LIKE 'P%'` and falls back to a sequential scan.
CREATE INDEX idx_case_files_case_key_pattern ON case_files (case_id, key text_pattern_ops);
