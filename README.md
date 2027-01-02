# NexusAI

Ask questions about your company's PDF documents and raise IT tickets from the same chat.
Everything runs on your own machine: no paid service, no API key, and documents are not sent to a cloud model.

This is a portfolio project, not a production system.

## The problem

Staff look for answers in long policy PDFs, then switch to another tool to report an IT problem. A chat assistant
can help with both, but only if it shows where an answer came from, never reveals a document the person may not
read, and never acts without their approval. NexusAI is an attempt at those three rules.

## Features

- Sign-in with two roles, ADMIN and EMPLOYEE.
- PDF upload. Documents are private by default. Owners and admins can share them; admins can publish to everyone.
- Answers from passages you are allowed to read, with file name and page. If no passage is relevant, you get a
  fixed refusal instead of a written answer.
- Follow-up questions, rewritten using your earlier questions and the last answer.
- "Raise a ticket" drafts a title and priority. No ticket exists until you confirm.
- Ticket status by number, limited to tickets you can see.
- Admin screen: counts, average search and model time, enabling or disabling users, sharing history, and all documents.

## Screenshots

Taken from a fresh clone running locally, with a fictional handbook.

**Chat:** answers with sources, a refusal when the documents do not cover the question, and a drafted ticket.

![Chat answering leave questions with sources](docs/screenshots/chat.png)

**Documents**

![Documents screen with the demo handbook indexed](docs/screenshots/documents.png)

**Tickets**

![Ticket list with one open ticket](docs/screenshots/tickets.png)

**Admin**

![Admin overview with counts and timings](docs/screenshots/admin.png)

## Stack

| Layer | Used |
|---|---|
| Backend | Java 21, Spring Boot 4.1, Spring Security (JWT), Spring AI 2.0, Flyway, PDFBox |
| Frontend | React 19, TypeScript, Vite |
| Data | PostgreSQL 16 with pgvector |
| Models | Ollama: `qwen2.5:3b` (chat), `nomic-embed-text` (embeddings) |
| Tooling | Docker Compose, GitHub Actions, JUnit, Testcontainers, Vitest, React Testing Library |

## Architecture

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

- **Indexing:** a job table (`FOR UPDATE SKIP LOCKED`), text extraction, overlapping passages, embeddings.
- **Permissions:** the access rule is inside the search SQL, so passages you may not read are never loaded.
- **Safe actions:** the model's tools only record arguments. They cannot reach the database. Server code checks
  ownership, and a ticket draft can be confirmed once, within 15 minutes.

More detail: [architecture](docs/architecture.md).

## Database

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
    users ||--o{ pending_actions : "user_id"
    users ||--o{ support_tickets : "requester_id"
    users |o--o{ support_tickets : "assignee_id"
    pending_actions |o--o| support_tickets : "action_id"
    users ||--o{ tool_execution_logs : "user_id"
    users ||--o{ document_access_changes : "changed_by"
    pending_actions |o--o{ tool_execution_logs : "action_id"
    chat_messages |o--o{ ai_request_logs : "message_id"
```

Columns, indexes and the permission model: [database design](docs/database-design.md).

## Run it

You need [Docker Desktop](https://www.docker.com/products/docker-desktop/), Node 22.12 or newer and
[Ollama](https://ollama.com). Java is only needed to run the backend tests. Commands are for Windows PowerShell.

**1. Get the code and the models**

```powershell
git clone https://github.com/Akshu0713/nexusai.git
cd nexusai
ollama pull qwen2.5:3b
ollama pull nomic-embed-text
```

**2. Configure**

```powershell
Copy-Item .env.example .env
# Prints a random value to use as JWT_SECRET
$b = New-Object byte[] 32; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); [Convert]::ToBase64String($b)
```

Open `.env` and set:

| Setting | Value |
|---|---|
| `DB_PASSWORD` | Any password. It is fixed when the database is first created |
| `JWT_SECRET` | The value printed above |
| `ADMIN_EMAIL` | The first administrator's email |
| `ADMIN_PASSWORD` | At least 12 characters. Used only when that account is first created |
| `REGISTRATION_ENABLED` | `true` only while you want people to create accounts |
| `DB_PORT` | Change it if 5432 is already in use |

**3. Start the database and backend**

```powershell
docker compose up -d --build
```

PostgreSQL with pgvector runs in Docker, so there is nothing else to install. Flyway creates the tables when the
backend starts. Ollama must be running on your machine.

**4. Start the frontend**

```powershell
cd frontend
npm ci
npm run dev
```

Open http://localhost:5173 and sign in with `ADMIN_EMAIL` and `ADMIN_PASSWORD`.

To stop, run `docker compose down` from the project folder. Your data is kept.

## API

With the backend running, every endpoint is listed at http://localhost:8080/swagger-ui.html. That page needs no
sign-in; set `API_DOCS_ENABLED=false` to turn it off.

| Area | Base path |
|---|---|
| Sign-in and registration | `/api/v1/auth` |
| Chat | `/api/v1/chat/sessions` |
| Documents and sharing | `/api/v1/documents` |
| Passage search | `/api/v1/search` |
| Draft confirm and cancel | `/api/v1/actions` |
| Tickets | `/api/v1/tickets` |
| Administration | `/api/v1/admin` |

## Test

Needs Java 21, Maven 3.9+ and a running Docker.

```powershell
cd backend
mvn verify
```

The screens have their own tests (Vitest and React Testing Library). They fake the backend, so they need
neither Java nor Ollama.

```powershell
cd frontend
npm ci
npm test
```

Integration tests use a real PostgreSQL with pgvector and **fake models**. They check permissions, confirmation
and citations, not the quality of answers.

## Measuring answer quality

`scripts/eval/rag-eval.mjs` asks a fixed set of questions of a running NexusAI with the real local models. It
uploads small documents about an invented company, then checks which page was retrieved, what was answered and
cited, whether unanswerable questions are refused, and whether a restricted document stays out. It writes
`scripts/eval/results.md` and deletes its own documents and chats afterwards.

It needs Node 20+, the app running, and an employee account that cannot read any other document (set documents
shared with it back to private first). The admin variables are optional and add the restricted-document check.

```powershell
$env:EVAL_EMAIL="employee@example.com";  $env:EVAL_PASSWORD="..."
$env:ADMIN_EMAIL="admin@example.com";    $env:ADMIN_PASSWORD="..."
node scripts\eval\rag-eval.mjs
```

The set is small and written by hand, and passes are judged by expected words. Treat it as a regression check,
not as an accuracy figure.

## Known limits

- A 3B model can give a wrong answer, even with a source next to it. Check the page.
- Sources are matched by the model's citation or by shared words. That is a pointer, not proof.
- Follow-ups are rewritten from your last three questions and the last answer. A small model can rewrite them
  wrongly; the chat shows what was searched for.
- A ticket is only offered when the message asks for one ("raise / create / open a ticket").
- Ticket status needs the number in the message, and fails if the small model does not call the tool.
- A ticket draft can be confirmed for 15 minutes. It comes back when you reopen its chat; drafts made before
  this feature do not.
- Text PDFs only. Scanned pages are not read.
- The relevance cut-off (`CHAT_MIN_SCORE`, 0.6) was set from a few questions on one document.
- Monitoring is timings and counts in the database, shown on the admin screen. There are no alerts or graphs.
- Ticket search and status filters cover only the page you are on. Other lists stop at 50 or 100 rows.
- Sign-in is limited to 5 attempts per 15 minutes for each email and address. Behind a proxy every user shares one address, so someone could lock another user's email out.
- Registration is off by default, and there is no admin screen for creating accounts yet. To add users, set
  `REGISTRATION_ENABLED=true`, let them register, then turn it off again.
- An admin can change sharing on any document, including to give themselves access. The change is recorded and the
  admin screen shows the newest 50, but nothing prevents it, and anyone with database access can edit the record.
- A document shared with you is used to answer your questions. Text in it can mislead an answer, though it cannot
  start an action.
- When registration is on, it reveals whether an email is already registered.
- An old answer is hidden while you cannot read every document it was written from, including after a document
  is deleted. The text stays in the database. Answers saved before this feature are checked by their citations only.
- Vector search applies permissions after the index finds candidates. With many documents, someone who may read
  only a few could get fewer results than exist, or none. Not tested at scale.
