ALTER TABLE cases
    DROP COLUMN original_case_id;

CREATE TABLE case_links
(
    id                  BIGSERIAL   PRIMARY KEY,
    from_case_id        BIGINT      NOT NULL,
    to_case_id          BIGINT      NOT NULL,
    link_type           VARCHAR(64) NOT NULL,
    created_by_user_uid UUID                 DEFAULT NULL,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_case_links_from_case FOREIGN KEY (from_case_id)
        REFERENCES cases (id)
        ON DELETE CASCADE,

    CONSTRAINT fk_case_links_to_case FOREIGN KEY (to_case_id)
        REFERENCES cases (id)
        ON DELETE CASCADE,

    CONSTRAINT case_links_no_self_link CHECK (from_case_id <> to_case_id)
);

CREATE UNIQUE INDEX ux_case_links_pair
    ON case_links (from_case_id, to_case_id, link_type);

CREATE INDEX ix_case_links_to_case
    ON case_links (to_case_id, link_type);

CREATE UNIQUE INDEX ux_case_links_single_refinement_parent
    ON case_links (from_case_id)
    WHERE link_type = 'LINK_REFINEMENT_PARENT';

COMMENT ON TABLE case_links IS
    'Links between cases, stored once in a canonical orientation and read from both ends: '
    'for link_type LINK_REFINEMENT_PARENT, from_case_id is the refinement and to_case_id its parent.';
