UPDATE cases
SET case_type = 'MODEL_PREPARATION'
WHERE UPPER(case_type) = 'MATCHING';

UPDATE case_history
SET payload = jsonb_set(payload, '{caseType}', '"MODEL_PREPARATION"')
WHERE UPPER(payload->>'caseType') = 'MATCHING';
