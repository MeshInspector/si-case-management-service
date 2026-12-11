ALTER TABLE comment_tags
    ADD COLUMN is_hidden BOOLEAN NOT NULL DEFAULT FALSE,
    DROP COLUMN is_removable,
    ADD CONSTRAINT uq_comment_tags_comment_name UNIQUE (comment_id, name_text);
