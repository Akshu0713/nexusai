CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE documents (
    id          UUID PRIMARY KEY,
    owner_id    UUID         NOT NULL REFERENCES users,
    title       VARCHAR(255) NOT NULL,
    storage_key VARCHAR(500) NOT NULL,
    sha256      VARCHAR(64)  NOT NULL,
    size_bytes  BIGINT       NOT NULL,
    category    VARCHAR(30)  NOT NULL,
    visibility  VARCHAR(10)  NOT NULL CHECK (visibility IN ('PRIVATE', 'SHARED', 'ORG')),
    status      VARCHAR(12)  NOT NULL CHECK (status IN ('PENDING', 'PROCESSING', 'READY', 'FAILED')),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_documents_owner ON documents (owner_id);

CREATE TABLE document_permissions (
    document_id UUID NOT NULL REFERENCES documents ON DELETE CASCADE,
    user_id     UUID NOT NULL REFERENCES users ON DELETE CASCADE,
    PRIMARY KEY (document_id, user_id)
);
CREATE INDEX ix_permissions_user ON document_permissions (user_id);

CREATE TABLE ingestion_jobs (
    id          UUID PRIMARY KEY,
    document_id UUID        NOT NULL REFERENCES documents ON DELETE CASCADE,
    status      VARCHAR(12) NOT NULL CHECK (status IN ('PENDING', 'RUNNING', 'DONE', 'FAILED')),
    attempts    INT         NOT NULL DEFAULT 0,
    locked_at   TIMESTAMPTZ,
    last_error  TEXT,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_jobs_pending ON ingestion_jobs (created_at) WHERE status = 'PENDING';

-- The vector size belongs to the EMBEDDING model (nomic-embed-text = 768),
-- never to the chat model. Changing embedding model needs a new migration and a full re-index.
CREATE TABLE document_chunks (
    id              UUID PRIMARY KEY,
    document_id     UUID        NOT NULL REFERENCES documents ON DELETE CASCADE,
    chunk_index     INT         NOT NULL,
    page_number     INT         NOT NULL,
    content         TEXT        NOT NULL,
    embedding       vector(768) NOT NULL,
    embedding_model VARCHAR(80) NOT NULL,
    UNIQUE (document_id, chunk_index)
);
CREATE INDEX ix_chunks_embedding ON document_chunks USING hnsw (embedding vector_cosine_ops);
