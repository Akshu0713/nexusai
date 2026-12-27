# NexusAI

Enterprise knowledge and workflow copilot. **Status: Phase 2 (authentication) passes its tests. The ticket API passes its tests. Document upload passes its tests. PDF indexing and search pass their tests. Cited chat answers pass their tests. Ticket drafting from chat passes its tests. The React UI builds; it is not yet tested against the real backend.**
There is no document upload, RAG or AI feature yet.

## Run

Everything runs locally and needs no paid service or API key.
Windows, PowerShell, from the project folder:

```powershell
powershell -ExecutionPolicy Bypass -File scripts/check-env.ps1   # read-only check
Copy-Item .env.example .env    # fill DB_PASSWORD, JWT_SECRET, ADMIN_PASSWORD
# JWT_SECRET value:
$b = New-Object byte[] 32; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); [Convert]::ToBase64String($b)
docker compose up --build
```

Ollama is not needed until Phase 4.

- Swagger UI: http://localhost:8080/swagger-ui.html
- Health: http://localhost:8080/actuator/health

## Test

Needs Java 21, Maven 3.9+ and a running Docker (tests start a real PostgreSQL with pgvector).

```bash
cd backend
mvn verify
```

## Try it

In Git Bash (PowerShell quoting differs):

```bash
curl -i -c jar.txt -H 'Content-Type: application/json' \
  -d '{"email":"me@example.com","password":"a-long-password-1","fullName":"Me"}' \
  http://localhost:8080/api/v1/auth/register

curl -H "Authorization: Bearer <accessToken>" http://localhost:8080/api/v1/users/me

curl -i -b jar.txt -c jar.txt -X POST -H 'X-CSRF-Protection: 1' \
  http://localhost:8080/api/v1/auth/refresh
```

## Known limits

- A disabled user keeps access until the access token expires (up to 15 minutes).
- No rate limiting on login yet (V2).
- Two browser tabs refreshing with the same token at once log the user out. The frontend must refresh once at a time.
- Registration reveals whether an email is already registered.

## Web UI

Start the backend first, then:

```sh
cd frontend
npm ci
npm run dev
```

Open http://localhost:5173.
