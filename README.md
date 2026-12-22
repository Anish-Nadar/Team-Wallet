# Legatio Team Wallet

Multi-tenant prepaid team wallet with an append-only, SHA-256 hash-chained ledger.

- **Backend:** Java 21, Spring Boot 3.3.4, Maven, PostgreSQL 16.4 (local isolated integration tests) / PostgreSQL 18.7 (Neon staging), Spring Data JPA, Flyway (`V1`–`V9`), Spring Validation, Spring Security (stateless HS256 JWT).
- **Frontend:** React 18, Vite 6, TypeScript, React Router v7 (Declarative Mode), Tailwind CSS, Axios, React Hook Form, Zod v4, `@hookform/resolvers` v7, Vitest v5 + React Testing Library.

## Deployed URLs

- **Backend API (Render):** https://legatio-team-wallet-api.onrender.com
- **Frontend (Vercel):** https://team-wallet-delta.vercel.app
- **Health check:** https://legatio-team-wallet-api.onrender.com/health

*(Note: Live deployment currently runs the commit prior to `V9` and `-XX:TieredStopAtLevel=1` until redeployed. Automated Chrome browser UI tests have not been executed locally because Chrome remote debugging was unavailable; frontend tests use Vitest + React Testing Library with mocked API calls.)*

## Repository Architecture

```text
.
├── pom.xml                               # Maven build (Spring Boot 3.3.4, Java 21)
├── .env.example                          # Backend environment variable template
├── src/main/java/com/legatio/wallet/
│   ├── auth/                             # POST /api/signup, POST /api/login
│   ├── business/                         # Business entity & FOR UPDATE lock query
│   ├── common/error/                     # ApiException, ErrorCode, GlobalExceptionHandler
│   ├── health/                           # GET /health
│   ├── idempotency/                      # IdempotencyRecord, SHA-256 fingerprinting, replay
│   ├── security/                         # SecurityConfig, JWT filter/service, CurrentTenant
│   ├── user/                             # User entity & service
│   └── wallet/                           # Wallet, ledger entries, refunds, IST time, SHA-256 chain
├── src/main/resources/db/migration/      # Flyway migrations V1__init.sql .. V9__*.sql
├── src/test/java/com/legatio/wallet/     # 11 unit/WebMvcTest classes (81 tests)
└── frontend/                             # Standalone React + Vite SPA
    ├── src/api/                          # auth.ts, wallet.ts, ledger.ts
    ├── src/components/                   # AppLayout, ProtectedRoute, ConfirmModal, ErrorAlert, etc.
    ├── src/context/                      # AuthContext (sessionStorage + expiry timer)
    ├── src/hooks/                        # useIdempotentAction (key reuse + double-submit guard)
    ├── src/lib/                          # apiClient, money (BigInt paise), time (IST), jwt, errors
    ├── src/pages/                        # Login, Signup, Dashboard, Topup, Spend, Ledger, Entry, Refund, Verify
    └── src/__tests__/                    # 6 Vitest + RTL test files (30 tests)
```

## Database Migrations (Flyway `V1`–`V8`)

- `V1__init.sql`: baseline migration (`SELECT 1;`).
- `V2__create_businesses_and_users.sql`: `businesses` and `users` (`fk_users_business`, `uk_users_email`, `idx_users_business_id`).
- `V3__create_ledger_entries.sql`: append-only `ledger_entries` (integer paise `BIGINT`, range `1..10000000`, **no stored balance column**).
- `V4__create_idempotency_records.sql`: `idempotency_records` (`BIGSERIAL`, `business_id VARCHAR(64)` FK, `UNIQUE (business_id, idempotency_key)`, `CHAR(64)` SHA-256 request hash, `JSONB` response body).
- `V5__add_refund_support_to_ledger_entries.sql`: `REFUND` entry type, `refund_of`, consistency and no-self-refund checks.
- `V6__harden_refund_integrity.sql`: composite uniqueness `(business_id, id)`, composite FK `(business_id, refund_of)`, and `trg_enforce_refund_target_is_spend`.
- `V7__add_audit_chain_to_ledger_entries.sql`: IST `day`, daily `seq`, `previous_digest`, `digest`, deterministic backfill, and uniqueness/format constraints.
- `V8__harden_referenced_spend_integrity.sql`: locks refund targets `FOR SHARE` and adds `trg_prevent_referenced_spend_type_change` so referenced `SPEND` rows cannot be reclassified via direct SQL.
- `V9__add_ledger_day_checkpoints.sql`: adds `ledger_day_checkpoints` (`business_id`, `day`, `entry_count`, `last_entry_id`, `last_digest`, `updated_at`) with backfill so `/api/ledger/verify` detects final-entry deletion and truncated days.

## API Endpoints

Every endpoint except `/health`, `/api/signup`, and `/api/login` requires `Authorization: Bearer <token>`. Missing or invalid tokens return `401 UNAUTHENTICATED`. Cross-business lookups always return `404 NOT_FOUND` (never `403`). Error responses use `{"code": "...", "detail": "..."}`.

| Method | Path | Auth | Headers | Success | Key Errors |
| --- | --- | --- | --- | --- | --- |
| `GET` | `/health` | Public | — | `200`: `{"ok": true}` | — |
| `POST` | `/api/signup` | Public | — | `201`: `{token, businessId, userId}` | `400 VALIDATION`, `409 EMAIL_TAKEN` |
| `POST` | `/api/login` | Public | — | `200`: `{token}` | `401 INVALID_CREDENTIALS` |
| `GET` | `/api/wallet` | Bearer JWT | — | `200`: `{balance}` (paise) | `401 UNAUTHENTICATED` |
| `POST` | `/api/topups` | Bearer JWT | `Idempotency-Key`, optional `X-Clock` | `201`: entry | `400`, `401`, `422 IDEMPOTENCY_MISMATCH` |
| `POST` | `/api/spends` | Bearer JWT | `Idempotency-Key`, optional `X-Clock` | `201`: entry | `400`, `401`, `409 INSUFFICIENT_FUNDS`, `422` |
| `POST` | `/api/spends/{id}/refunds` | Bearer JWT | `Idempotency-Key`, optional `X-Clock` | `201`: entry | `400`, `401`, `404 NOT_FOUND`, `409 REFUND_EXCEEDS_SPEND`, `422` |
| `GET` | `/api/entries/{id}` | Bearer JWT | — | `200`: entry | `401`, `404 NOT_FOUND` |
| `GET` | `/api/ledger?day=YYYY-MM-DD` | Bearer JWT | — | `200`: `{day, entries}` (`seq` asc; defaults to today IST) | `400`, `401` |
| `GET` | `/api/ledger/verify?day=YYYY-MM-DD` | Bearer JWT | — | `200`: `{day, ok, count, lastDigest, firstBadEntryId}` | `400`, `401` |

## How Overdrafts Are Prevented Under Concurrent Spends

Balance is never stored as a mutable column; it is computed inside PostgreSQL from `ledger_entries` (`TOPUP + REFUND - SPEND`). Every money-writing transaction (`topUp`, `spend`, `refund`) executes inside `@Transactional` and acquires a **PostgreSQL row-level pessimistic write lock** (`SELECT ... FOR UPDATE`) on the authenticated business row (`businesses`) via `BusinessRepository.findByIdForUpdate(businessId)` **before** reading idempotency state, computing the balance or remaining refundable spend, allocating the next daily `seq`, or computing `previous_digest`/`digest`.

Because every concurrent write for the same business serializes on that database row lock (rather than JVM-only `synchronized` blocks or in-memory maps):
- Concurrent spends cannot overdraw the wallet across single or multiple app instances.
- Concurrent partial refunds cannot exceed the original spend amount.
- Concurrent writes on the same `(business_id, day)` cannot fork the SHA-256 digest chain or duplicate `seq` numbers.

## How Retries and Idempotency Are Handled

Every write endpoint requires `Idempotency-Key` (1–64 printable characters; missing/invalid returns `400 VALIDATION`). Inside the business-row-locked transaction:
1. `RequestFingerprintService` computes a SHA-256 hash over the HTTP endpoint string and deserialized payload.
2. `IdempotencyService` looks up `(business_id, idempotency_key)`:
   - Same key + matching `request_hash` → replays the exact stored HTTP status and `JSONB` response body without writing a new ledger entry.
   - Same key + different `request_hash` (different payload or different endpoint) → throws `422 IDEMPOTENCY_MISMATCH`.
   - Same key from a different business → scoped independently by `UNIQUE (business_id, idempotency_key)`.
3. Deterministic business errors (`409 INSUFFICIENT_FUNDS`, `409 REFUND_EXCEEDS_SPEND`, `404 NOT_FOUND` on refund target) are stored and replayed consistently. Unexpected database/server exceptions roll back the ledger entry, wallet effect, and idempotency record atomically.
4. On the frontend, `useIdempotentAction` pairs a synchronous in-flight ref guard with a disabled button to prevent double-clicks, preserves the `Idempotency-Key` across network/5xx retries, and resets it after deterministic 4xx failures so users can correct inputs or balance and submit a new action.

## Audit Digest Chain & Coverage

SHA-256 over UTF-8, lowercase 64-char hex, `\n` delimiter:

- **Genesis digest** for `(businessId, day)`:
  ```text
  sha256hex("genesis" + "\n" + businessId + "\n" + day)
  ```
- **Entry digest** (`amount` as plain integer paise, `createdAt` as `yyyy-MM-dd'T'HH:mm:ss.SSS'Z'`):
  ```text
  sha256hex(previousDigest + "\n" + id + "\n" + type + "\n" + amount + "\n" + createdAt + "\n" + businessId)
  ```

| Field | In digest formula? | Checked by `/api/ledger/verify`? | Notes |
| --- | --- | --- | --- |
| `previousDigest` | Yes | Yes | Matches genesis digest (`seq = 1`) or prior entry's `digest` |
| `id` | Yes | Yes | Direct hash input |
| `type` | Yes | Yes | Direct hash input |
| `amount` | Yes | Yes | Plain integer paise |
| `createdAt` | Yes | Yes | UTC millis; verify also rejects sub-ms drift and day mismatch |
| `businessId` | Yes | Yes | Bound in genesis and every entry digest |
| `day` | Indirect (genesis) | Yes | Verified against `Asia/Kolkata` date of `createdAt` |
| `seq` | Indirect (order) | Yes | Contiguous `1..N` with no gaps, duplicates, or swaps |
| `memo` | **No** | **No** | Excluded per assessment §4 formula |
| `refundOf` | **No** | **No** | Excluded per assessment §4 formula (structurally constrained by `V5`/`V6`/`V8`) |

**Known verification blind spot:** Because `ledger_day_checkpoints` lives in the same PostgreSQL database as `ledger_entries`, deleting the final entry (or altering only the checkpoint or only the ledger) is detected, **but** a malicious DBA or attacker with full DB write access who modifies **both** tables together (or rewrites an entire day's chain and updates its checkpoint) cannot be detected without an external immutable checkpoint outside PostgreSQL.

## Environment Variables

### Backend (`.env.example`)
- Required: `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `JWT_SECRET` (at least 32 UTF-8 bytes).
- Optional: `JWT_EXPIRATION_SECONDS` (`86400`), `JWT_ISSUER` (`legatio-team-wallet`), `CORS_ALLOWED_ORIGINS` (empty by default; comma-separated explicit frontend origins without wildcards, e.g. `https://wallet.example.com`), `DB_POOL_MAX_SIZE` (`10`), `DB_POOL_MIN_IDLE` (`2`), `SERVER_PORT` (`8080`), `LOG_LEVEL_ROOT` (`INFO`), `LOG_LEVEL_APP` (`INFO`).

### Frontend (`frontend/.env.example`)
- `VITE_API_BASE_URL` (leave empty in local dev to use Vite's same-origin proxy; set to the deployed API base URL in cross-origin production builds).
- `VITE_DEV_PROXY_TARGET` (`http://127.0.0.1:8080`, used by Vite dev server proxy only).

## Running Locally

### 1. Backend
Ensure PostgreSQL 16 is running and the target database exists, then:

```powershell
$env:DB_URL = "jdbc:postgresql://localhost:5432/legatio_wallet"
$env:DB_USERNAME = "legatio"
$env:DB_PASSWORD = "change-me"
$env:JWT_SECRET = "replace-with-a-random-secret-at-least-32-bytes"
mvn spring-boot:run
```

Or build and run the JAR:

```powershell
mvn -B package -DskipTests
java -jar target/legatio-team-wallet-0.0.1-SNAPSHOT.jar
```

### 2. Frontend

```powershell
Set-Location frontend
npm install
npm run dev
```

Open `http://localhost:5173`. Vite proxies `/api` and `/health` to `http://127.0.0.1:8080`.

## Running Tests

### Backend (unit & WebMvcTest suite)
```bash
mvn test
```

### Frontend (Vitest + React Testing Library, production build & security audit)
```bash
cd frontend
npm test
npm run build
npm audit --omit=dev
```
