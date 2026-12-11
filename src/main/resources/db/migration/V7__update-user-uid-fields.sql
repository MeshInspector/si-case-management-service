ALTER TABLE cases ADD COLUMN created_by_uid UUID;
ALTER TABLE cases ADD COLUMN updated_by_uid UUID;
ALTER TABLE cases ADD COLUMN locked_by_uid UUID;
ALTER TABLE cases DROP COLUMN locked_by;

ALTER TABLE case_files ADD COLUMN created_by_uid UUID;
ALTER TABLE case_files ADD COLUMN updated_by_uid UUID;

CREATE INDEX idx_case_files_case_id ON case_files (case_id);
ALTER TABLE case_comments ADD COLUMN updated_by_uid UUID;
