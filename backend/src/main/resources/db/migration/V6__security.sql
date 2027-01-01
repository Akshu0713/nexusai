-- Failed and in-progress sign-in attempts. The key is a hash, so no email or address is stored.
CREATE TABLE login_attempts (
    key_hash    CHAR(64)    PRIMARY KEY,
    attempts    INT         NOT NULL,
    window_ends TIMESTAMPTZ NOT NULL
);

-- Who changed which document's access. No foreign key to documents: the record outlives a deletion.
CREATE TABLE document_access_changes (
    id             BIGSERIAL    PRIMARY KEY,
    document_id    UUID         NOT NULL,
    document_title VARCHAR(255) NOT NULL,
    changed_by     UUID         NOT NULL REFERENCES users,
    old_visibility VARCHAR(10),              -- null when uploaded directly as organisation-wide
    new_visibility VARCHAR(10)  NOT NULL,
    added_users    UUID[]       NOT NULL,
    removed_users  UUID[]       NOT NULL,
    created_at     TIMESTAMPTZ  NOT NULL
);
