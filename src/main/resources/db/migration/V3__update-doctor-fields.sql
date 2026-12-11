ALTER TABLE cases ADD COLUMN doctor_first_name VARCHAR(255);
ALTER TABLE cases ADD COLUMN doctor_last_name VARCHAR(255);

ALTER TABLE cases DROP COLUMN doctor;

CREATE INDEX idx_cases_doctor_first_name ON cases (doctor_first_name);
CREATE INDEX idx_cases_doctor_last_name ON cases (doctor_last_name);
