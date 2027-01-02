# NexusAI architecture

Diagrams are Mermaid, which GitHub draws on the page. The overview is also in
[architecture-diagram.mmd](architecture-diagram.mmd).

## Overview

```mermaid
flowchart TB
    browser["React app (Vite dev server)<br/>access token in memory,<br/>refresh token in HttpOnly cookie"]

    subgraph backend["Spring Boot backend"]
        security["Spring Security<br/>JWT check, role check, deny by default"]
        controllers["REST controllers /api/v1"]
        chat["ChatService<br/>fixed rules choose one path"]
        docs["DocumentService"]
        actions["ActionService<br/>confirm or cancel a draft"]
        tickets["TicketService<br/>ownership and status rules"]
        worker["IngestionWorker<br/>scheduled, one job at a time"]
        search["SearchRepository<br/>permission rule inside the SQL"]
    end

    db[("PostgreSQL + pgvector")]
    files[("PDF files on disk")]
    ollama["Ollama (local)<br/>qwen2.5:3b, nomic-embed-text"]

    browser -->|HTTP + JSON| security --> controllers
    controllers --> chat
    controllers --> docs
    controllers --> actions
    controllers --> tickets
    chat -->|document question| search
    chat -->|status request| tickets
    chat -->|rewrite, answer, embed, pick tool| ollama
    chat -->|store messages| db
    chat -->|store drafts, log status lookups| actions
    actions -->|only after the user confirms| tickets
    actions --> db
    tickets --> db
    search --> db
    docs -->|document row and queued job| db
    docs -->|save upload| files
    worker -->|claim job: SKIP LOCKED| db
    worker -->|read PDF| files
    worker -->|embed passages| ollama
```

One Spring Boot application, one PostgreSQL database and a local Ollama. It is a layered monolith, not
microservices. Docker Compose runs the backend and database; the frontend runs with `npm run dev`; Ollama runs
on the host.

## Request lifecycle and sign-in

1. Sign-in returns a JWT access token (HS256, 15 minutes) and sets a refresh token in an HttpOnly cookie (7 days).
2. The browser sends the access token as a Bearer header. Spring Security checks signature, issuer and expiry, then that
   the account is still enabled (one database lookup per request).
3. Everything outside `/api/v1/auth/**`, health and API docs needs a token. `/api/v1/admin/**` needs the ADMIN role.
4. Services then check ownership, taking the user ID from the token and never from the request body.
5. Each refresh replaces the refresh token. Using an old one again revokes all of that user's refresh tokens.
   Only a hash of the token is stored.
6. The two cookie endpoints (refresh, logout) also require a custom header as CSRF protection.
7. Sign-in is limited to 5 attempts in 15 minutes for one email from one address. The count is in the database.
8. Registration is off unless `REGISTRATION_ENABLED=true`.

## PDF ingestion

```mermaid
flowchart LR
    up["Upload<br/>PDF signature, 20 MB limit,<br/>duplicate hash"] --> save["Save file, then<br/>document + job rows"]
    save --> claim["Worker claims job"]
    claim --> text["PDFBox: text per page"]
    text --> chunk["Split: up to 1200 characters,<br/>200 overlap"]
    chunk --> embed["Ollama embeddings<br/>16 passages per call"]
    embed --> store["One transaction:<br/>replace chunks, mark READY"]
    text -. "no text or broken PDF" .-> failed["FAILED"]
    embed -. "model unavailable:<br/>retried, FAILED after 3 attempts" .-> claim
```

The upload request only saves the file and queues a job. A scheduled worker does the slow part. It claims a job
with `FOR UPDATE SKIP LOCKED`, so two workers cannot take the same one, and a job left running for ten minutes is
picked up again.

## What happens to a chat message

Fixed wording in the Java code chooses the path, not the model, because a small local model is unreliable at
choosing between answering and acting.

```mermaid
flowchart TD
    q["User message"] --> r1{"Asks to raise<br/>a ticket?"}
    r1 -->|yes| draft["Model calls proposeTicket<br/>(records a title and priority)"]
    draft --> pending["Server stores a PENDING draft"]
    pending --> confirm{"User confirms<br/>within 15 minutes?"}
    confirm -->|yes| ticket["Ticket created"]
    confirm -->|no| nothing["Nothing is created"]
    r1 -->|no| r2{"Ticket number and<br/>a status word?"}
    r2 -->|yes| status["Model calls getTicketStatus<br/>(records a number)"]
    status --> check["Server checks the number matches the message,<br/>then reads as the signed-in user"]
    check --> fixed["Fixed-text reply"]
    r2 -->|no| r3{"Small talk only?"}
    r3 -->|yes| greet["Fixed greeting"]
    r3 -->|no| rewrite["Rewrite follow-up if needed"]
    rewrite --> find["Embed, then search only<br/>readable passages (top 4, min score 0.6)"]
    find --> r4{"Any passage?"}
    r4 -->|no| refuse["Fixed refusal"]
    r4 -->|yes| answer["Model answers from passages,<br/>citations attached"]
```

## Controlled tool execution

| Tool | What the model can do | What the server decides |
|---|---|---|
| `proposeTicket` | Suggest a title and priority | Length and allowed values. The description is the user's own message. Stores a draft only |
| `getTicketStatus` | Pass back a ticket number | Number must match the one typed. Ownership and role come from the token. Reply is fixed text |

The model has no database access: a tool call only records its arguments. Only the first call counts, and
`returnDirect` ends the exchange so it cannot loop. Attempts are written to `tool_execution_logs`.

The status tool is a demonstration of tool calling. The server has already read the number from the message, so
the lookup would work without the model.

## Trust boundaries

- **Documents are untrusted.** Passages are sent to the model as information, with an instruction not to follow
  them. That instruction is not a guarantee: a shared document can still mislead an answer. It cannot create a
  ticket, because drafting is chosen from the user's message and creation needs the user's confirmation.
- **Model output is untrusted.** Tool arguments are validated before use.
- **Permissions are applied in the search query**, so unreadable passages are never loaded.

## Limits that come from this design

- Each answer records the documents it was written from. It is hidden, and kept out of follow-ups, while the
  reader cannot read all of them. Answers saved before this was recorded are checked by their citations only.
- Every authenticated request reads the user's row, so that disabling takes effect at once.
- PDFs are on local disk, so a second server would need shared storage.
- One worker processes one document at a time.
- A chat request waits for the model. There is no streaming.
- An admin can change sharing on any document, including to give themselves access. It is recorded, not prevented.
- An answer can be wrong even with a citation. The citation shows the source, it does not prove the claim.
