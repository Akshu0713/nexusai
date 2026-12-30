# NexusAI

Ask questions about your company's PDF documents and raise IT tickets from the same chat.
Everything runs on your own machine: no paid service, no API key, and documents are not sent to a cloud model.

This is a portfolio project, not a production system.

## What it does

- Sign in as ADMIN or EMPLOYEE.
- Upload PDFs. They are private by default; owners can share them and admins can publish them to everyone.
- Ask a question. The answer comes from passages you are allowed to read, with file name and page to check.
  If nothing relevant is found, it says so without asking the model.
- Write "raise a ticket" with your problem. The model drafts a title and priority. Nothing is saved until you confirm.
- Screens for registration (off by default), document sharing and tickets. Admins can move tickets along.
- Admin screen: counts, average search and model time, enabling or disabling users, and all documents.

## How it works

```
React (Vite) ──/api──> Spring Boot ──> PostgreSQL + pgvector
                            │
                            └──> Ollama (qwen2.5:3b, nomic-embed-text)
```

- **Indexing:** a job table (`FOR UPDATE SKIP LOCKED`), PDFBox text extraction, overlapping chunks, embeddings.
- **Permissions:** the access rule is inside the search SQL, so passages you may not read are never loaded.
- **Ticket status:** ask "what is the status of ticket #1?". The model calls a tool with the number; the code
  checks it matches what you typed, reads the ticket as you, and writes the reply.
- **Safe actions:** the model's ticket tool only records a suggestion. It cannot reach the database, and the ticket
  description is the user's own message. Confirmation is checked for owner, expiry (15 minutes) and single use.

Java 21, Spring Boot 4.1, Spring AI 2.0, Spring Security (JWT), Flyway, React 19, TypeScript, Docker Compose.

## Run

Needs Docker Desktop, Node 22.12 or newer and [Ollama](https://ollama.com). Commands are for Windows PowerShell.

```powershell
ollama pull qwen2.5:3b
ollama pull nomic-embed-text

Copy-Item .env.example .env    # then fill in DB_PASSWORD, JWT_SECRET, ADMIN_PASSWORD
# For a demo with more than one user, also set REGISTRATION_ENABLED=true
# This prints a value for JWT_SECRET:
$b = New-Object byte[] 32; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); [Convert]::ToBase64String($b)

docker compose up -d --build
cd frontend
npm ci
npm run dev
```

Open http://localhost:5173 and sign in with `ADMIN_EMAIL` and `ADMIN_PASSWORD`.
The API is described at http://localhost:8080/swagger-ui.html.

Design: [architecture](docs/architecture.md) and [database](docs/database-design.md).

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

## Known limits

- A 3B model can give a wrong answer, even with a source next to it. Check the page.
- Sources are matched by the model's citation or by shared words. That is a pointer, not proof.
- Follow-ups are rewritten from your last three questions only, not from earlier answers, so "explain the second
  point" does not work. The rewrite can be wrong; the chat shows what was searched for.
- A ticket is only offered when the message asks for one ("raise / create / open a ticket").
- Ticket status needs the number in the message, and fails if the small model does not call the tool.
- A ticket draft's buttons are lost if you reload or switch chats.
- Text PDFs only. Scanned pages are not read.
- The relevance cut-off (`CHAT_MIN_SCORE`, 0.6) was set from a few questions on one document.
- Monitoring is timings and counts in the database, shown on the admin screen. There are no alerts or graphs.
- The ticket list does not show who raised a ticket, and lists stop at 50 or 100 rows.
- Sign-in is limited to 5 attempts per 15 minutes for each email and address. The count is held in memory, and
  behind a proxy every user shares one address, so someone could lock another user's email out.
- A disabled user keeps access for up to 15 minutes, until the access token expires.
- Registration is off by default, and there is no admin screen for creating accounts yet. To add users, set
  `REGISTRATION_ENABLED=true`, let them register, then turn it off again.
- An admin can change sharing on any document, including to give themselves access. This is not audited.
- A document shared with you is used to answer your questions. Text in it can mislead an answer, though it cannot
  start an action.
- Registration reveals whether an email is already registered.
