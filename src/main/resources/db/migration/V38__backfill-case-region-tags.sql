-- Other regions are set manually after this migration
INSERT INTO case_tags (case_id, name_text, value_text, created_by_uid)
SELECT c.id, 'region', 'us-east-1', '00000000-0000-0000-0000-000000000000'
FROM cases c
WHERE NOT EXISTS (SELECT 1 FROM case_tags t WHERE t.case_id = c.id AND t.name_text = 'region');

UPDATE pending_s3_deletion
SET region = 'us-east-1'
WHERE region IS NULL AND account_uid IS NOT NULL;
