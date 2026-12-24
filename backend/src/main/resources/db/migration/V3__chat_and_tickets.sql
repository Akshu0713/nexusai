CREATE TABLE chat_sessions (
    id         UUID PRIMARY KEY,
    user_id    UUID         NOT NULL REFERENCES users,
    title      VARCHAR(200) NOT NULL,
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_sessions_user ON chat_sessions (user_id, updated_at DESC);

CREATE TABLE chat_messages (
    id         UUID PRIMARY KEY,
    session_id UUID        NOT NULL REFERENCES chat_sessions ON DELETE CASCADE,
    role       VARCHAR(10) NOT NULL CHECK (role IN ('USER', 'ASSISTANT')),
    content    TEXT        NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_messages_session ON chat_messages (session_id, created_at);

CREATE TABLE message_citations (
    id          UUID PRIMARY KEY,
    message_id  UUID NOT NULL REFERENCES chat_messages ON DELETE CASCADE,
    chunk_id    UUID REFERENCES document_chunks ON DELETE SET NULL,
    document_id UUID REFERENCES documents ON DELETE SET NULL,
    page_number INT  NOT NULL,
    snippet     TEXT NOT NULL
);
CREATE INDEX ix_citations_message ON message_citations (message_id);

CREATE TABLE pending_actions (
    id          UUID PRIMARY KEY,
    session_id  UUID        NOT NULL REFERENCES chat_sessions ON DELETE CASCADE,
    user_id     UUID        NOT NULL REFERENCES users,
    action_type VARCHAR(30) NOT NULL,
    payload     JSONB       NOT NULL,
    status      VARCHAR(12) NOT NULL CHECK (status IN ('PENDING', 'CONFIRMED', 'CANCELLED', 'EXPIRED')),
    expires_at  TIMESTAMPTZ NOT NULL
);

CREATE TABLE support_tickets (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    requester_id UUID         NOT NULL REFERENCES users,
    assignee_id  UUID REFERENCES users,
    action_id    UUID UNIQUE REFERENCES pending_actions ON DELETE SET NULL,
    title        VARCHAR(200) NOT NULL,
    description  TEXT         NOT NULL,
    status       VARCHAR(12)  NOT NULL CHECK (status IN ('OPEN', 'IN_PROGRESS', 'RESOLVED', 'CLOSED')),
    priority     VARCHAR(8)   NOT NULL CHECK (priority IN ('LOW', 'MEDIUM', 'HIGH')),
    version      BIGINT       NOT NULL DEFAULT 0,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_tickets_requester ON support_tickets (requester_id, status);

CREATE TABLE tool_execution_logs (
    id          UUID PRIMARY KEY,
    user_id     UUID        NOT NULL REFERENCES users,
    action_id   UUID REFERENCES pending_actions ON DELETE SET NULL,
    tool_name   VARCHAR(50) NOT NULL,
    arguments   JSONB       NOT NULL,
    outcome     VARCHAR(20) NOT NULL,
    duration_ms INT         NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE ai_request_logs (
    id                UUID PRIMARY KEY,
    message_id        UUID REFERENCES chat_messages ON DELETE SET NULL,
    model             VARCHAR(80) NOT NULL,
    retrieval_ms      INT,
    llm_ms            INT,
    prompt_tokens     INT,
    completion_tokens INT,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now()
);
