# NexusAI database design

PostgreSQL 16 with pgvector. Flyway owns the schema (`backend/src/main/resources/db/migration`, V1 to V7) and
Hibernate only validates against it. The diagram is also in [er-diagram.mmd](er-diagram.mmd).

```mermaid
erDiagram
    roles ||--o{ users : "role_id"
    users ||--o{ refresh_tokens : "user_id"
    users ||--o{ documents : "owner_id"
    documents ||--o{ document_permissions : "document_id"
    users ||--o{ document_permissions : "user_id"
    documents ||--o{ ingestion_jobs : "document_id"
    documents ||--o{ document_chunks : "document_id"
    users ||--o{ chat_sessions : "user_id"
    chat_sessions ||--o{ chat_messages : "session_id"
    chat_messages ||--o{ message_citations : "message_id"
    document_chunks |o--o{ message_citations : "chunk_id"
    documents |o--o{ message_citations : "document_id"
    chat_sessions ||--o{ pending_actions : "session_id"
    chat_messages |o--o{ pending_actions : "message_id"
    users ||--o{ pending_actions : "user_id"
    users ||--o{ support_tickets : "requester_id"
    users |o--o{ support_tickets : "assignee_id"
    pending_actions |o--o| support_tickets : "action_id"
    users ||--o{ tool_execution_logs : "user_id"
    users ||--o{ document_access_changes : "changed_by"
    pending_actions |o--o{ tool_execution_logs : "action_id"
    chat_messages |o--o{ ai_request_logs : "message_id"
    roles {
        smallint id PK
        varchar name UK
    }
    users {
        uuid id PK
        smallint role_id FK
        varchar email
        varchar password_hash
        varchar full_name
        boolean enabled
        timestamptz created_at
    }
    refresh_tokens {
        uuid id PK
        uuid user_id FK
        varchar token_hash UK
        timestamptz expires_at
        timestamptz revoked_at
    }
    documents {
        uuid id PK
        uuid owner_id FK
        varchar title
        varchar storage_key
        varchar sha256
        bigint size_bytes
        varchar category
        varchar visibility
        varchar status
        timestamptz created_at
    }
    document_permissions {
        uuid document_id PK, FK
        uuid user_id PK, FK
    }
    ingestion_jobs {
        uuid id PK
        uuid document_id FK
        varchar status
        int attempts
        timestamptz locked_at
        text last_error
        timestamptz created_at
    }
    document_chunks {
        uuid id PK
        uuid document_id FK
        int chunk_index
        int page_number
        text content
        vector_768 embedding
        varchar embedding_model
    }
    chat_sessions {
        uuid id PK
        uuid user_id FK
        varchar title
        timestamptz updated_at
    }
    chat_messages {
        uuid id PK
        uuid session_id FK
        varchar role
        text content
        uuid_array source_documents
        timestamptz created_at
    }
    message_citations {
        uuid id PK
        uuid message_id FK
        uuid chunk_id FK
        uuid document_id FK
        int page_number
        text snippet
        int number
    }
    pending_actions {
        uuid id PK
        uuid session_id FK
        uuid message_id FK
        uuid user_id FK
        varchar action_type
        jsonb payload
        varchar status
        timestamptz expires_at
    }
    support_tickets {
        bigint id PK
        uuid requester_id FK
        uuid assignee_id FK
        uuid action_id FK, UK
        varchar title
        text description
        varchar status
        varchar priority
        bigint version
        timestamptz created_at
    }
    tool_execution_logs {
        uuid id PK
        uuid user_id FK
        uuid action_id FK
        varchar tool_name
        jsonb arguments
        varchar outcome
        int duration_ms
        timestamptz created_at
    }
    login_attempts {
        char_64 key_hash PK
        int attempts
        timestamptz window_ends
    }
    document_access_changes {
        bigint id PK
        uuid document_id
        varchar document_title
        uuid changed_by FK
        varchar old_visibility
        varchar new_visibility
        uuid_array added_users
        uuid_array removed_users
        timestamptz created_at
    }
    ai_request_logs {
        uuid id PK
        uuid message_id FK
        varchar model
        int retrieval_ms
        int llm_ms
        int prompt_tokens
        int completion_tokens
        timestamptz created_at
    }
```

`vector_768` in the diagram is the pgvector type `vector(768)`.

## Tables

| Table | Holds | Keys and rules |
|---|---|---|
| `roles` | ADMIN, EMPLOYEE | PK `id`, unique `name` |
| `users` | Accounts | PK `id`, FK `role_id`, unique `lower(email)` |
| `refresh_tokens` | Hashed refresh tokens | FK `user_id`, unique `token_hash` |
| `documents` | One row per uploaded PDF | FK `owner_id`. Visibility PRIVATE, SHARED or ORG |
| `document_permissions` | Who a SHARED document is shared with | PK (`document_id`, `user_id`) |
| `ingestion_jobs` | Work queue for indexing | FK `document_id`. PENDING, RUNNING, DONE, FAILED |
| `document_chunks` | Passages and their embeddings | Unique (`document_id`, `chunk_index`) |
| `chat_sessions` | Conversations | FK `user_id` |
| `chat_messages` | Questions and answers | FK `session_id`. USER or ASSISTANT |
| `message_citations` | Sources shown under an answer | FK `message_id`, `chunk_id`, `document_id` |
| `pending_actions` | Drafts waiting for the user | FK `session_id`, `message_id`, `user_id`. JSONB `payload` |
| `support_tickets` | Tickets | FK `requester_id`, unique `action_id`, `version` column |
| `tool_execution_logs` | Tool calls and outcomes | FK `user_id`, `action_id`. JSONB `arguments` |
| `ai_request_logs` | Model name and timings for document questions | FK `message_id` |

## Permission model

A user may read a document if any one of these is true:

1. they own it;
2. its visibility is ORG;
3. its visibility is SHARED and `document_permissions` has a row for them.

The rule is part of the SQL, both for listing documents and for vector search. The ADMIN role does not add read
access to content, but an admin can change sharing, re-index and delete any document.

## Draft and ticket

A draft is a `pending_actions` row that lasts 15 minutes. Confirming runs one conditional update
(`status = 'PENDING'`, right owner, not expired) and creates the ticket in the same transaction. Two simultaneous
confirmations cannot both change the row, and `support_tickets.action_id` is unique as a second guard.

Ticket status changes use the `version` column, so a change based on a stale copy is rejected.

## Indexes

| Index | Used for |
|---|---|
| `ix_chunks_embedding` (HNSW, cosine) | Nearest-passage search |
| `ux_users_email` on `lower(email)` | Sign-in, and no duplicate accounts by letter case |
| `refresh_tokens.token_hash` (unique) | Looking up a refresh token |
| `ix_refresh_tokens_user` | Revoking a user's tokens |
| `ix_documents_owner`, `ix_permissions_user` | Permission checks |
| `ix_jobs_pending` (partial, PENDING only) | Finding the next job |
| `ix_sessions_user`, `ix_messages_session` | Chat list and history |
| `ix_citations_message` | Loading citations |
| `ix_tickets_requester` (`requester_id`, `status`) | My tickets |

## What deleting does

- **A document:** removes its jobs, passages and permissions. Citation rows stay with their links emptied, and are no
  longer shown. Answers written from it are hidden. Their text and snippets remain in the database.
- **Sharing history:** kept. It has no foreign key to the document and stores the title at the time of the change.
- **A chat:** removes its messages, citations and drafts. Tickets and logs stay, with their links emptied.
- **A user:** not supported. Accounts are disabled instead.

## Known gaps

- `support_tickets.assignee_id`, `ai_request_logs.prompt_tokens` and `completion_tokens` are never filled.
- The status `EXPIRED` is allowed but never written. An old draft stays PENDING and is refused on confirm.
- An HNSW index applies the permission filter after finding the nearest candidates. With many documents, a user
  who may read only a few could get fewer passages than exist for them, or none. This has not been tested at scale.
- `ingestion_jobs.document_id`, `pending_actions.session_id` and the log tables have no index of their own.
