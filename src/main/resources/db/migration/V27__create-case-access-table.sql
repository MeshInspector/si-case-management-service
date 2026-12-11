CREATE TABLE case_access
(
    id                  BIGSERIAL   PRIMARY KEY,
    case_id             BIGINT      NOT NULL,
    user_uid            UUID                 DEFAULT NULL,
    group_uid           UUID                 DEFAULT NULL,
    created_by_user_uid UUID                 DEFAULT NULL,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_case_access_case FOREIGN KEY (case_id)
        REFERENCES cases (id)
        ON DELETE CASCADE,

    CONSTRAINT case_access_subject_check CHECK (
        (user_uid IS NOT NULL AND group_uid IS NULL)
        OR
        (user_uid IS NULL AND group_uid IS NOT NULL)
    )
);

-- Uniqueness: a case can be shared with a given user / group at most once.
CREATE UNIQUE INDEX ux_case_access_case_user
    ON case_access (case_id, user_uid)
    WHERE user_uid IS NOT NULL;

CREATE UNIQUE INDEX ux_case_access_case_group
    ON case_access (case_id, group_uid)
    WHERE group_uid IS NOT NULL;

-- Lookup: "which cases is this user / group allowed to see".
CREATE INDEX ix_case_access_user_case
    ON case_access (user_uid, case_id)
    WHERE user_uid IS NOT NULL;

CREATE INDEX ix_case_access_group_case
    ON case_access (group_uid, case_id)
    WHERE group_uid IS NOT NULL;

COMMENT ON TABLE case_access IS
    'Per-case access grants. Each row grants one subject access to one case: '
    'either a single user (user_uid) or a whole user group (group_uid), never both. '
    'Used only for callers WITHOUT the view_all_account_cases permission: such a caller '
    'sees a case only if it belongs to their account AND a matching row exists here '
    '(granted to them directly, or to one of their groups). The case creator gets access '
    'via a row with their own user_uid. Callers with view_all_account_cases bypass this table entirely.';
