
CREATE TABLE case_history (
  id              BIGSERIAL      PRIMARY KEY,
  uid             UUID           NOT NULL UNIQUE DEFAULT gen_random_uuid(),
  created_at      TIMESTAMP      NOT NULL DEFAULT NOW(),
  case_id         BIGINT         NOT NULL,
  actor_uid       UUID           NULL, -- NULL for system events
  actor_type      VARCHAR(16) NOT NULL DEFAULT 'user', -- user/system
  event_type      VARCHAR(64) NOT NULL,
  payload         JSONB       NOT NULL,
  schema_version  INT         NOT NULL DEFAULT 1,
  visibility      VARCHAR(16) NOT NULL DEFAULT 'user' -- user/internal/admin
);

ALTER TABLE case_history
  ADD CONSTRAINT fk_case_history_case
    FOREIGN KEY (case_id) REFERENCES cases(id) ON DELETE CASCADE;

CREATE INDEX idx_case_history_case_time ON case_history (case_id, created_at DESC);
CREATE INDEX idx_case_history_actor ON case_history (actor_uid);
CREATE INDEX idx_case_history_type ON case_history (event_type);
CREATE INDEX idx_case_history_payload_gin ON case_history USING GIN (payload);
