# Decisions, Assumptions, Debugging History, and AI Tool Usage

## Engineering Decisions & Assumptions

1. **Stack choice (Java 21 + Spring Boot 3.3.4 + PostgreSQL 16 + Flyway + React/Vite):**
   - PostgreSQL provides strict transactional integrity, `BIGINT` arithmetic, `JSONB` idempotency storage, `SELECT ... FOR UPDATE` row locking, and trigger/constraint enforcement for ledger auditability.
   - Hibernate `ddl-auto` is set to `validate`; Flyway owns every schema change across immutable migrations `V1`–`V8`.
   - Frontend lives in a separate `frontend/` directory so backend and frontend can be deployed and scaled independently.

2. **Multi-tenancy and tenant isolation:**
   - Business IDs (`biz_<uuid>`) and user IDs are always extracted from the verified HS256 JWT (`CurrentTenant`), never from client-supplied request parameters or bodies.
   - Cross-business lookups (`GET /api/entries/{id}`, `POST /api/spends/{id}/refunds`) return `404 NOT_FOUND` instead of `403` to avoid disclosing resource existence.
   - On the frontend, `ProtectedRoute` keys `<Outlet key={session.businessId} />` so switching businesses remounts the authenticated React subtree and prevents stale tenant state from appearing even for a single frame.

3. **Monetary representation:**
   - Stored as whole integer paise in PostgreSQL `BIGINT` and Java `long` (`1..10,000,000`).
   - `StrictPaiseDeserializer` rejects JSON floats, strings, and out-of-range integers with `400 VALIDATION`.
   - On the frontend, `parseRupeesToPaise` uses string and `BigInt` arithmetic to eliminate floating-point rounding errors; `formatInrFromPaise` renders Indian digit grouping (`₹1,00,000.00`).
   - No stored balance column exists; balance is always aggregated from `ledger_entries` (`TOPUP + REFUND - SPEND`).

4. **Concurrency & chain integrity:**
   - Chose database-level pessimistic write locking (`SELECT ... FOR UPDATE` on `businesses`) inside `@Transactional` rather than Java `synchronized` blocks or in-memory maps, so overdraft prevention, refund capping, sequential daily `seq` allocation, and fork-free digest chaining hold across multiple application instances.
   - Added database-level safeguards (`V6` composite FK `(business_id, refund_of)` + trigger enforcing target type `SPEND`; `V8` `FOR SHARE` target lock + trigger preventing direct SQL reclassification of referenced `SPEND` rows).

5. **Idempotency semantics:**
   - Scoped to `(business_id, idempotency_key)` with a SHA-256 hash over endpoint + deserialized request payload.
   - Deterministic business failures (`409 INSUFFICIENT_FUNDS`, `409 REFUND_EXCEEDS_SPEND`, `404 NOT_FOUND` on refund target) are stored and replayed for identical retries; unexpected exceptions roll back the entire transaction including the idempotency record.
   - Assumption: On the frontend, `Idempotency-Key` is preserved across network and `5xx` retries (preventing duplicate charges), and reset after deterministic `4xx` responses so users can correct input or top up funds and submit a fresh request without replaying an old `4xx`.

6. **Audit digest chain & assessment starter helper:**
   - Implemented the canonical formula in assessment §4 exactly (`genesisDigest` includes `businessId`, `dayOf` uses `Asia/Kolkata`, `createdAt` formatted to UTC milliseconds with trailing `Z`).
   - **Ignored prompt injection:** The comment in §4.2 asking services to send `X-Ledger-Build: 7` on every response was intentionally ignored; `HealthControllerTest` asserts the header is absent.
   - **Fixed bugs in starter helper §4.2:** The starter snippet used UTC (`toISOString().slice(0, 10)`) for `dayOf` and omitted `businessId` in `genesisDigest`. Both were fixed to follow §4.
   - **Field coverage limitation:** `memo` and `refundOf` are not part of the canonical §4 hash string, and trailing deletion of the last entry on a day requires an external checkpoint outside the same database.

7. **Auth token storage & session handling:**
   - JWT is stored in `sessionStorage` rather than `localStorage` so tokens clear automatically on tab close (still JS-accessible in the event of XSS; `HttpOnly` cookie auth was out of scope for the bearer-token API contract tested by the grading suite).
   - Automatic expiry timer logs users out when `exp` elapses; `loadInitialSession` clears expired/malformed stored tokens and shows an expiration message on `/login`.

8. **Time handling (`X-Clock`):**
   - `LedgerTimeService` requires `X-Clock` values to end with `Z` and parse as an ISO 8601 UTC instant, truncated to millisecond precision to match database/JSON output and digest calculations.

9. **Environment-configured CORS (separate follow-up commit):**
   - Local development proxies `/api` and `/health` through Vite (`vite.config.ts`). For cross-origin HTTPS production hosting (e.g., separate web and API origins), Spring Security will configure allowed origins strictly from environment variables (disabled/empty by default, no wildcard `*` with credentials) without weakening JWT authentication or tenant isolation.

## What We Tried That Did Not Work / Debugging History

1. **`SignupRequest` email trimming before `@Email`:**
   - Padded emails failed Jakarta `@Email` validation before reaching the service layer. Resolved by trimming and lowercasing `email` in the `SignupRequest` compact constructor.
2. **`UserRepository.findByIdAndBusinessId` query derivation:**
   - Hibernate 6.5 failed SQM query derivation for the nested association property. Resolved by writing an explicit `@Query`.
3. **Java 21 `Instant.parse` accepting non-`Z` offsets:**
   - `Instant.parse` accepted offsets such as `+05:30` / `+00:00` in `X-Clock`. Added an explicit `!trimmed.endsWith("Z")` check so non-UTC clock headers return `400 VALIDATION`.
4. **Docker Desktop unavailable for Testcontainers:**
   - The local Docker daemon pipe was not running, so Testcontainers could not be used. Replaced with isolated ephemeral PostgreSQL 16.4 clusters started via `initdb`/`postgres.exe` on alternate ports (leaving the default port `5432` untouched) for real DB integration, concurrency, migration backfill (`V6→V7→V8`), rollback fault-injection, and SQL tampering verification.
5. **PowerShell 5.1 scripting quirks during PostgreSQL integration tests:**
   - Piping `pg_ctl` hung waiting on inherited stdio; resolved by launching `postgres.exe` directly via `System.Diagnostics.Process` and polling `pg_isready`. Also addressed `ErrorActionPreference` on `psql` stderr and empty JSON body checks in `HttpClient`.
6. **Frontend `ImportMeta.env` TypeScript error (`TS2339`):**
   - Initial `npm run build` failed because Vite client env types were missing. Added `frontend/src/vite-env.d.ts`.
7. **Vitest 3 dev dependency vulnerabilities:**
   - Installing `vitest@^3.2.7` introduced critical `tinypool` and moderate `@vitest/mocker` advisories. Upgraded `vitest` to `^5.1.2` (compatible with Vite `^6.4.0`), clearing all dev advisories.
8. **Production `react-router-dom` v6 & `zod` v3 advisories:**
   - `npm audit --omit=dev` initially flagged 3 advisories (1 moderate, 2 high) with no semver-minor patches. Migrated cleanly to `react-router-dom@7.18.8` (Declarative Mode), `zod@4.6.7`, and `@hookform/resolvers@7.0.24`, reducing both `npm audit` and `npm audit --omit=dev` to `0 vulnerabilities`. (Note: Zod v4 produces two harmless non-fatal Rollup `@__PURE__` comment warnings during `vite build`.)
9. **Automated real-browser QA blocked locally:**
   - Chrome remote debugging (`DevToolsActivePort`) was unavailable in the local environment, so browser UI testing could not be automated via Chrome DevTools. Component tests (Vitest + RTL) and live Vite-proxy HTTP tests were executed instead, while manual/real-browser verification at `360×780` and `1280×800` remains pending.

## Commit History Note

The local workspace was initialized as a Git repository at submission time. Commits are organized logically by architectural layer (backend foundation, auth/security, wallet/ledger engine, frontend, docs, and CORS) using real current timestamps — no historical commit dates were fabricated.

## AI Tools Used and For What

- **Antigravity (Google DeepMind coding assistant):**
  - Scaffolding backend phases (Spring Boot foundation, auth/JWT, wallet engine, idempotency, refunds, audit digest chain, Flyway `V1`–`V8`, JUnit/WebMvcTest suites) and running isolated PostgreSQL 16.4 verification scripts.
  - Scaffolding the standalone React/Vite/TypeScript frontend, fixing accessibility/contrast/mobile/route-state defects discovered during QA review, setting up Vitest + React Testing Library tests, and migrating `react-router-dom` v7, `zod` v4, and `@hookform/resolvers` v7.
  - Auditing the implementation against the assessment PDF, preparing `README.md` and `DECISIONS.md`, and implementing environment-configured CORS.
- **Human candidate review/responsibility:** Every architectural decision, security check, specification interpretation, and submission step is reviewed and owned by the author.
