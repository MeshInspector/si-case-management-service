UPDATE cases c
SET created_by_uid = first_event.actor_uid
FROM (
    SELECT DISTINCT ON (h.case_id) h.case_id, h.actor_uid
    FROM case_history h
    WHERE h.event_type = 'CASE_CREATED' AND h.actor_uid IS NOT NULL
    ORDER BY h.case_id, h.created_at, h.id
) AS first_event
WHERE c.id = first_event.case_id
  AND c.created_by_uid IS NULL;
