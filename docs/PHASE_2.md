# Phase 2 walkthrough: setup and authentication

Read the modules in this order. Answer each question aloud before moving on.

## 1. Schema (`db/migration`)
Flyway runs the SQL once, in version order. Hibernate only validates (`ddl-auto: validate`).
All approved tables exist now; Java entities are added with the module that uses them.
- Why never edit V1 after it has run somewhere?
- What breaks if `ddl-auto: update` is used in production?

## 2. Configuration
Secrets come from environment variables and have no defaults, so a misconfigured app fails at startup.
`EmbeddingSchemaValidator` stops startup if the embedding dimension or model does not match stored data.
- Two models both output 768 numbers. Why can their vectors still not be mixed?

## 3. Request path
`RequestLoggingFilter` -> Spring Security filters -> `DispatcherServlet` -> controller -> service -> repository.
The resource-server filter verifies signature, expiry and issuer, then `roleConverter` maps `role` to `ROLE_*`.
URL rules in `SecurityConfig` end with `anyRequest().authenticated()`: a new endpoint is private by default.
- Which component returns 401, and which returns 403?
- Why does `GlobalExceptionHandler` not produce the 401 for a bad token?

## 4. Tokens (`AuthService`)
| Token | Lifetime | Lives in | Revocable |
| --- | --- | --- | --- |
| Access (JWT) | 15 min | client memory | No |
| Refresh (random) | 7 days | HttpOnly cookie, hash in DB | Yes |

Rotation: `revokeIfActive` is a conditional UPDATE, so two concurrent uses cannot both succeed.
`noRollbackFor` keeps the "revoke everything" write when the method then throws.
- Remove `noRollbackFor`. Which test fails, and why?
- Why SHA-256 for refresh tokens but BCrypt for passwords?

## 5. Users
`open-in-view: false` means lazy relations cannot load in the controller, so `UserRepository`
uses `@EntityGraph`. That also avoids N+1 when listing users.
DTOs (`UserResponse`) keep `passwordHash` out of JSON.
- Turn on `logging.level.org.hibernate.SQL=debug`, remove the entity graph on `findAll`, and count queries.

## 6. Tests
`AuthServiceTest` uses mocks: fast, checks decisions. `AuthFlowIntegrationTest` uses the real
filter chain and database: checks wiring. Mocks cannot prove that security rules apply.

## Debugging
| Symptom | Look at |
| --- | --- |
| Startup: "Schema validation" error | Entity and migration disagree |
| Startup: placeholder `JWT_SECRET` | `.env` not loaded |
| Every request 401 | Token expired, wrong secret, or issuer mismatch |
| Refresh 400 | Missing `X-CSRF-Protection` header |
| Cookie not sent locally | `COOKIE_SECURE=true` over plain http |

## Your exercise (do this yourself)
1. Delete the `authorizeHttpRequests` block and rewrite it from memory. Run the tests.
2. Write `PATCH /api/v1/admin/users/{id}` to disable a user and revoke their refresh tokens, with a test.
   An admin must not be able to disable themselves. Send it for review.
