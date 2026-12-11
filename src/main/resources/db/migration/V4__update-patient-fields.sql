ALTER TABLE cases ADD COLUMN patient_first_name VARCHAR(255);
ALTER TABLE cases ADD COLUMN patient_last_name VARCHAR(255);

ALTER TABLE cases DROP COLUMN patient;

CREATE INDEX idx_cases_patient_first_name ON cases (patient_first_name);
CREATE INDEX idx_cases_patient_last_name ON cases (patient_last_name);
