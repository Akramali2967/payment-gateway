# Payment Gateway Backend

A production-grade, Razorpay-inspired payment gateway backend I'm building to go deep on the
backend engineering that sits *underneath* any payment system, independent of who's actually
moving the money. It does not talk to a real card network or bank — a **Merchant** registers,
creates payment **Orders**, runs simulated payment **Transactions** against them (initiate →
capture/fail → refund), and receives **Webhook** notifications when those transactions change
state — all behind JWT auth, per-merchant rate limiting, and idempotent order creation.

## My Current Status

Single-pass scaffold is done and compiles/runs locally (`mvn spring-boot:run` with the `local`
profile, H2 in memory). Everything described below — auth, orders, transactions, webhooks,
rate limiting, admin endpoints — exists as code on `main`, but it's still the initial scaffold
and hasn't been exercised against real MySQL/Redis or under load.

What's solid:
- Compiles, boots, and the H2/local profile path works end to end.
- Unit + integration test scaffolding exists (`*ServiceTest`, `*IntegrationTest`).

What's not yet verified by me:
- Full Docker Compose stack (MySQL + Redis) — written, not yet run start-to-finish.
- Concurrent idempotency/optimistic-locking behavior under actual race conditions (currently
  reasoned about, not load-tested).
- Webhook retry/backoff timing in a live run.

Next steps I'm planning: stand up the Compose stack, run the full test suite against it, then
write a couple of concurrency tests that actually try to break idempotency and optimistic locking.

## What I Learned Building This

This project was my way of internalizing concepts I'd only read about before — the goal of each
section below isn't just "what the code does" but what I had to understand to write it correctly:

- **Refresh-token rotation + reuse detection** — why a single leaked refresh token shouldn't let
  an attacker silently ride along forever, and how token *families* let you nuke an entire
  rotation chain the moment reuse is detected.
- **Idempotency as a server guarantee, not a client convention** — the Redis-cache-then-DB-constraint
  pattern, and why the DB unique constraint is the actual source of truth (Redis is just a fast path).
- **Optimistic vs. pessimistic locking** — when a `@Version` check is enough (low-frequency state
  transitions) versus when you'd actually need row locks.
- **Atomicity under concurrency with Redis** — why a token-bucket rate limiter has to be a single
  Lua script (`EVAL`) instead of separate read/write calls, or two requests can both slip through
  on the same "1 token left" read.
- **Fail-open vs. fail-closed tradeoffs** — deciding that a Redis outage should degrade rate
  limiting (fail open) rather than take the whole API down over a non-critical dependency.
- **Async event delivery with backoff** — why webhook retries need exponential backoff instead of
  a fixed interval, so a struggling endpoint isn't hammered while it's already failing.

## Architecture Diagram (ASCII)

```
                                   ┌────────────────────┐
                                   │   Merchant Client   │
                                   └──────────┬─────────┘
                                              │ HTTPS (JWT Bearer + Idempotency-Key)
                                              ▼
                          ┌───────────────────────────────────────┐
                          │         Spring Security Filter         │
                          │  JwtAuthenticationFilter → RateLimit   │
                          │         Interceptor → Controller       │
                          └───────────────────┬─────────────────────┘
                                              ▼
              ┌────────────┬───────────────┬──────────────┬───────────────┐
              │AuthService │ OrderService  │TransactionSvc│  AdminService │
              └─────┬──────┴──────┬────────┴──────┬───────┴───────┬───────┘
                    │             │               │               │
                    ▼             ▼               ▼               ▼
            ┌──────────────────────────────────────────────────────────┐
            │                  MySQL (orders, transactions,            │
            │           merchants, refresh_tokens, webhooks)           │
            └──────────────────────────────────────────────────────────┘
                    │             │
                    ▼             ▼
            ┌───────────────┐ ┌─────────────────────────┐
            │ Redis (token  │ │   WebhookService (async) │
            │ bucket +      │ │  → merchant callback URL │
            │ idempotency)  │ │  retry @Scheduled job    │
            └───────────────┘ └─────────────────────────┘
```

## Tech Stack

| Technology | Version | Purpose |
|---|---|---|
| Java | 17 | Language runtime |
| Spring Boot | 3.2.x | Application framework |
| Spring Security | 6.x | Stateless JWT authentication & method-level RBAC |
| Spring Data JPA / Hibernate | 6.x | ORM, repositories, optimistic locking, auditing |
| MySQL | 8.0 | Primary datastore (production) |
| H2 | runtime | In-memory datastore for `local`/`test` profiles |
| Redis | 7.x | Token-bucket rate limiting, idempotency-key cache |
| Maven | 3.9 | Build tool |
| JUnit 5 / Mockito | latest | Unit & integration testing |
| Lombok | 1.18.x | Boilerplate reduction (getters/setters/builders) |
| Docker / Docker Compose | — | Containerized local environment |

## Core Features

- Merchant registration & login with BCrypt password hashing
- Stateless JWT access tokens (15 min) + persisted, rotating refresh tokens (7 days)
- Refresh-token reuse detection: replaying a used token revokes the *entire* token family
- HttpOnly, Secure, SameSite=Strict refresh-token cookie; server-side logout
- RBAC via `@PreAuthorize` (`MERCHANT`, `ADMIN`)
- Idempotent order creation via `Idempotency-Key` header, Redis-cached + DB-enforced
- Full payment state machine: PENDING → INITIATED → CAPTURED/FAILED → REFUNDED
- Optimistic locking (`@Version`) on `Order` and `Transaction`
- Async webhook delivery on every transaction state change, with exponential-backoff retries
- Per-merchant token-bucket rate limiting (plan-based quotas), atomic via a Redis Lua script
- Admin endpoints: list/suspend/unsuspend merchants, platform analytics
- Global `@ControllerAdvice` exception handling with a consistent JSON error shape
- Soft-delete (`is_active`) for merchants; `created_at`/`updated_at` auditing on every entity

## Payment Lifecycle

```
                 createOrder()
   ┌─────────┐  ─────────────▶  ┌──────────┐
   │ (none)  │                 │ PENDING  │
   └─────────┘                 └────┬─────┘
                                     │ initiatePayment()
                                     ▼
                               ┌──────────┐
                               │INITIATED │
                               └────┬─────┘
                       capture()    │    fail(reason)
                  ┌──────────────────┴──────────────────┐
                  ▼                                      ▼
            ┌──────────┐                           ┌──────────┐
            │ CAPTURED │                           │  FAILED  │  (terminal)
            └────┬─────┘                           └──────────┘
                  │ refund()
                  ▼
            ┌──────────┐
            │ REFUNDED │  (terminal)
            └──────────┘
```

Every arrow above is a guarded transition in `TransactionService` / `OrderService` — any other
edge (e.g. `FAILED → REFUNDED`) throws `InvalidStateTransitionException`.

## Project Structure

```
payment-gateway/
├── pom.xml
├── Dockerfile
├── docker-compose.yml
├── .env.example
└── src/
    ├── main/java/com/paymentgateway/
    │   ├── PaymentGatewayApplication.java     # Spring Boot entry point
    │   ├── config/                            # Bean wiring: security, CORS, Redis, web, JPA auditing
    │   ├── controller/                        # REST endpoints — thin, delegate to services
    │   ├── dto/
    │   │   ├── request/                       # Validated inbound payloads
    │   │   └── response/                      # Outbound shapes (never raw entities)
    │   ├── entity/                             # JPA entities — the persistence model
    │   ├── enums/                              # Role, Plan, OrderStatus, TransactionStatus, WebhookStatus
    │   ├── exception/                          # Custom exceptions + GlobalExceptionHandler
    │   ├── filter/                             # JwtAuthenticationFilter, RateLimitInterceptor
    │   ├── repository/                         # Spring Data JPA interfaces
    │   ├── security/                           # JwtService, MerchantPrincipal, UserDetailsService
    │   └── service/                            # All business logic lives here
    ├── main/resources/
    │   ├── application.yml                     # default (MySQL/Redis) profile
    │   ├── application-local.yml                # H2, no external deps, for local dev
    │   └── db/migration/schema.sql               # annotated DDL, loaded via spring.sql.init
    └── test/
        ├── java/com/paymentgateway/service/      # unit tests, mocked repositories
        └── java/com/paymentgateway/integration/  # @SpringBootTest, real H2 + filter chain
```

Why this shape: each package is a *layer*, not a feature — controllers never touch repositories
directly, services never know about HTTP, and entities never leave the service layer (DTOs are
the only thing that crosses the controller boundary). This keeps the dependency direction one-way
(`controller → service → repository → entity`) so any layer can be tested or replaced in isolation.

## API Reference

| Method | Path | Auth | Role | Description |
|---|---|---|---|---|
| POST | `/api/v1/auth/register` | No | — | Register a new merchant, returns access token |
| POST | `/api/v1/auth/login` | No | — | Login, returns access token + sets refresh cookie |
| POST | `/api/v1/auth/refresh` | Cookie | — | Rotates refresh token, returns new access token |
| POST | `/api/v1/auth/logout` | Cookie | — | Revokes the refresh-token family |
| POST | `/api/v1/orders` | JWT | MERCHANT, ADMIN | Idempotent order creation (`Idempotency-Key` header) |
| GET | `/api/v1/orders/{id}` | JWT | MERCHANT, ADMIN | Fetch one order (own orders only, unless ADMIN) |
| GET | `/api/v1/orders` | JWT | MERCHANT, ADMIN | Paginated list, optional `status` filter |
| POST | `/api/v1/transactions/initiate` | JWT | MERCHANT, ADMIN | Start a payment attempt against an order |
| POST | `/api/v1/transactions/{id}/capture` | JWT | MERCHANT, ADMIN | Mark a transaction CAPTURED |
| POST | `/api/v1/transactions/{id}/fail` | JWT | MERCHANT, ADMIN | Mark a transaction FAILED with a reason |
| POST | `/api/v1/transactions/{id}/refund` | JWT | MERCHANT, ADMIN | Refund a CAPTURED transaction |
| GET | `/api/v1/admin/merchants` | JWT | ADMIN | List all merchants |
| POST | `/api/v1/admin/merchants/{id}/suspend` | JWT | ADMIN | Suspend a merchant |
| POST | `/api/v1/admin/merchants/{id}/unsuspend` | JWT | ADMIN | Reinstate a merchant |
| GET | `/api/v1/admin/analytics` | JWT | ADMIN | Total captured revenue + transaction counts by status |

## Auth Flow

1. **Login** — credentials are verified by Spring Security's `AuthenticationManager`. On success,
   `AuthService` issues a 15-minute JWT access token (returned in the JSON body) and a brand-new
   refresh-token *family* (a random 64-byte secret, SHA-256 hashed before being persisted, raw
   value set as an HttpOnly/Secure/SameSite=Strict cookie).
2. **Authenticated requests** — `JwtAuthenticationFilter` (a `OncePerRequestFilter`) reads the
   `Authorization: Bearer <jwt>` header, validates the signature/expiry, and populates Spring
   Security's `SecurityContext` so `@PreAuthorize` and the rate limiter can see who's calling.
3. **Refresh** — when the access token expires, the client calls `/auth/refresh` with the cookie.
   The token is looked up by hash; if valid and unused, it's marked `revoked` and a **new** token
   in the same family replaces it (rotation). A new access token is also issued.
4. **Reuse detection** — if a refresh token that's already `revoked` is presented again, that's
   either a double-submit or a stolen, already-used token — we can't tell which, so we revoke
   *every* token in that family (`revokeAllByFamilyId`), forcing a fresh login and invalidating
   anything an attacker might be holding.
5. **Logout** — revokes the whole family tied to the current cookie, server-side, so the cookie
   is dead even if the client never deletes it.

## Idempotency

`POST /api/v1/orders` requires an `Idempotency-Key` header. `OrderService` checks, in order:

1. **Redis** (`idempotency:order:{merchantId}:{key}` → orderId, 24h TTL) — a cache hit returns the
   existing order without touching the database at all.
2. **Database** (`UNIQUE(merchant_id, idempotency_key)`) — on a cache miss, this is both the
   correctness check (returns the existing order if the key was used before) and the source of
   truth under a race: if two requests with the same key insert concurrently, the loser's insert
   throws a constraint violation, which is caught and translated into "return the winner's order"
   instead of a 500.

Replaying the same key with a **different** amount/currency throws `DuplicateIdempotencyKeyException`
(409) — that's a client bug, not a safe retry.

## Rate Limiting

Each merchant has a Redis-backed token bucket sized to their plan (`BASIC` = 60 req/min, `PRO` =
300 req/min by default, configurable via env vars). The bucket refills continuously at
`capacity / 60` tokens per second. Every check-and-decrement happens inside a single **Lua script**
executed atomically by Redis (`EVAL`) — doing the read-then-write as two separate `RedisTemplate`
calls would let concurrent requests race past the same "1 token left" read and both be allowed
through. If Redis itself is unreachable, the limiter **fails open** (allows the request, logs an
error) rather than taking the whole API down over a non-critical dependency.

## Webhook System

Every transaction state change calls `WebhookService.dispatchEvent(...)`, which runs `@Async` (its
own thread pool) so a slow merchant endpoint never blocks the API response. Each attempt is logged
as its own `Webhook` row. On failure, the next retry is scheduled with exponential backoff
(2s, 4s, 8s for attempts 1–3); a `@Scheduled` job polls for due retries every 30 seconds. After 3
failed attempts the webhook is marked `EXHAUSTED` and never retried again.

## Database Schema

- `merchants` — tenant root; `email`/`api_key` uniquely indexed; `is_active` for soft suspension.
- `orders` — belongs to a `merchant`; `UNIQUE(merchant_id, idempotency_key)`; `@Version` for optimistic locking.
- `transactions` — belongs to an `order`, denormalizes `merchant_id` for fast tenant-scoped queries; `@Version` locked.
- `webhooks` — one row per delivery *attempt*, references `transaction`; tracks `attempt_count`/`next_retry_at`.
- `refresh_tokens` — references `merchant`; `token_hash` unique; `family_id` groups a rotation chain.

Full DDL with rationale comments: [`src/main/resources/db/migration/schema.sql`](src/main/resources/db/migration/schema.sql).

## Getting Started

### Prerequisites

- Java 17 (this project does **not** compile cleanly under newer JDKs due to a Lombok/annotation-processor
  incompatibility we hit during scaffolding — use JDK 17 or 21, not 23+)
- Maven 3.9+
- Docker & Docker Compose (for the full MySQL+Redis stack)

### Environment Variables

See [`.env.example`](.env.example) for the full annotated list (`DB_*`, `JWT_*`, `RATE_LIMIT_*`).
Copy it to `.env` and fill in real values before running Compose.

### Run with Docker Compose

```bash
cp .env.example .env   # edit JWT_SECRET at minimum
docker compose up --build
# API available at http://localhost:8080
```

### Run Locally without Docker

```bash
# Uses H2 in-memory DB — no MySQL/Redis required for the API itself,
# though RateLimitService and OrderService idempotency will fail-open/skip caching without Redis.
export SPRING_PROFILES_ACTIVE=local
mvn spring-boot:run
```

## Running Tests

```bash
# Unit tests only (mocked repositories, no DB/Redis needed)
mvn test -Dtest='*ServiceTest'

# Integration tests (spins up an embedded H2 context + full Spring Security filter chain)
mvn test -Dtest='*IntegrationTest'

# Everything
mvn test
```

## Design Decisions

- **Stateless JWT over server sessions** — horizontally scales without sticky sessions or a shared
  session store; the tradeoff (can't instantly revoke a live access token) is mitigated by keeping
  access tokens short-lived (15 min) and putting revocation power in the refresh-token layer instead.
- **Redis for rate limiting, not an in-memory counter** — an in-process counter would give every
  app instance its own independent quota; Redis gives one shared, atomic counter across however
  many instances are running.
- **Idempotency enforced at the API layer (header + cache + DB constraint), not left to the client**
  — payment APIs get retried by definition (network blips, client timeouts); making duplicate-safety
  a server guarantee is what lets clients retry blindly without double-charging anyone.
- **Optimistic locking on `Order`/`Transaction`** — these rows are mutated by short, infrequent
  transitions (capture, refund) rather than high-frequency writes, so the low overhead of optimistic
  locking (a version check) is preferable to pessimistic row locks that would serialize unrelated requests.
- **Exponential backoff for webhooks** — a struggling merchant endpoint shouldn't be hammered at a
  fixed interval (which just adds load to an already-failing system); backing off geometrically gives
  it room to recover while still retrying promptly for transient blips.

## Known Limitations & Future Improvements

- No real payment network integration — capture/fail are simulated outcomes, not real charges.
- Webhook retry scheduling runs in-process (`@Scheduled`); a multi-instance deployment needs a
  distributed lock (e.g. ShedLock) to avoid duplicate retry attempts across instances.
- No pagination/cursor strategy beyond Spring Data's offset-based `Pageable` — fine at this scale,
  would need keyset pagination for very large order tables.
- API-key-based server-to-server auth is modeled on the `Merchant` entity but not yet wired into
  a separate authentication flow (only email/password + JWT is implemented end-to-end).
- No structured audit log of admin actions (suspend/unsuspend) beyond the `updated_at` timestamp.

## Author

Built by Md Akram Ali as a portfolio/learning project to go deep on payment-gateway backend
patterns — auth, idempotency, concurrency control, and async delivery — without needing a real
payment processor in the loop.
