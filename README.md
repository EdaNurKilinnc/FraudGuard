# FraudGuard

A Java/Spring Boot backend for explainable, rule-based financial transaction risk assessment with company-scoped access controls. Developed as a Computer Engineering graduation project.

The current checkpoint covers stages 01–06: transaction APIs, a rule engine, risk scoring, versioned persistence, company isolation, user authentication, optional idempotency and atomic transaction audit events. Stage 07.1 adds an opt-in Supabase database profile; cloud schema/data migration and application validation remain pending. Machine learning and the React interface are planned.

## Implemented features

- Transaction processing, lookup by ID and pagination through response DTOs.
- Request validation and structured HTTP 400/401/403/404/409 responses.
- A `FraudRule` extension point, separate rule evaluation, scoring and decision components.
- The current `HighAmountRule`: amounts greater than `100000` receive 100 risk points and `SUSPICIOUS`; valid amounts at or below the threshold receive 0 points and `APPROVED`.
- Rule codes, explanations and assessment version (`rules-v1`) persisted with the result. The score is a rule-based score, not a predicted fraud probability.
- Company-scoped reads and pagination: another company's transaction is returned as 404.
- Random API keys stored as SHA-256 digests; revoked keys and inactive companies cannot authenticate.
- Session authentication, logout and CSRF protection for dashboard APIs; BCrypt password hashes.
- `ADMIN` can create users in its own company. `ADMIN` and `ANALYST` can read their company's transactions.
- Existing sessions are checked against current account/company activity and role when accessing dashboard business endpoints.
- Optional company-scoped idempotency keys replay the original response; newly created transactions receive one atomic audit event.
- Flyway migrations V1–V6 for the existing application, plus the V7 idempotency/audit schema foundation; PostgreSQL JSONB details and Hibernate schema validation.

### Stage 06.1 schema foundation

`V7__create_idempotency_and_audit.sql` defines:

- `idempotency_records`: a unique `(company_id, request_key)`, a SHA-256 request digest, `PROCESSING`/`COMPLETED` state and a completed JSONB response snapshot.
- `transaction_audit_events`: company, transaction, event type and timezone-aware timestamp; one `TRANSACTION_CREATED` event per transaction.
- Composite transaction/company foreign keys to prevent cross-company links.
- CHECK constraints to reject incomplete completed results and inconsistent timestamps.

Keys are defined as 1–128 ASCII letters, digits or `._:-`. Only successful HTTP 200 result snapshots are stored. No automatic expiry policy is implemented.

V7 is tested on isolated H2 and disposable local PostgreSQL databases. **An existing database must receive V7 through a reviewed, backed-up migration before using the current transaction creation code**, even without an idempotency header. Normal startup does not enable automatic production migrations.

### Stage 06.2 request processing

An optional `Idempotency-Key` header on `POST /api/v1/transactions/process` enables company-scoped duplicate protection after V7 is installed:

| Request | Behavior |
| --- | --- |
| No header | Existing behavior: process a new transaction |
| First valid key | Claim key, assess transaction and store the response in one transaction |
| Same company/key and equivalent payload | Return the original response DTO; no new assessment or transaction |
| Same company/key with different payload | HTTP 409 |
| Same key in another company | Independent processing |
| Invalid or duplicate header | HTTP 400 |

The SHA-256 fingerprint covers the endpoint/version, trusted company ID, merchant ID, customer ID and normalized amount. JSON property order and equivalent numeric scales (`100` versus `100.00`) do not change identity. Identifier whitespace is preserved; keys are not silently trimmed.

The coordinator uses `READ_COMMITTED` isolation and a PostgreSQL `INSERT ... ON CONFLICT DO NOTHING` claim. Concurrent requests wait for the winning transaction; after commit, duplicates read its completed response. Failed processing rolls back both the new transaction and its key reservation. A previously committed `PROCESSING` row receives 409 rather than being silently reprocessed. Replays use the stored snapshot even if the transaction is subsequently changed. Replay guarantees hold while the record is retained.

### Stage 06.3 atomic audit events

Every new transaction created through `FraudDetectionService` writes one `TRANSACTION_CREATED` event with the trusted company ID, persisted transaction ID and database timestamp. The existing V7 foreign key enforces company ownership, and its unique constraint prevents duplicate creation events. Replays and GET requests do not add events. Existing transactions are preserved without inventing historical creation events.

`TransactionAuditRepository` uses the existing `JdbcTemplate` dependency. Its `MANDATORY` transaction propagation requires an existing transaction; the surrounding JPA transaction also covers the JDBC insert. An audit failure rolls back the financial transaction and, for keyed requests, its key reservation. Failure while completing the cached response rolls back the audit event too. Audit failure is deliberately propagated rather than hidden.

All transaction creation now requires V7, including requests without an idempotency header. Back up existing databases and verify the restore and migration before upgrading. Normal startup keeps automatic schema changes disabled; the SQL migration files have not been rewritten.

## Architecture

```mermaid
flowchart TD
    C[API client] --> K[API-key security chain]
    D[Dashboard client] --> S[Session security chain + CSRF]
    K --> TC[Transaction Controller / DTO validation]
    S --> UC[User / Dashboard Controller]
    TC -->|POST| I[IdempotentTransactionService]
    TC -->|GET| FS[FraudDetectionService]
    I --> FS
    I --> IR[IdempotencyRepository / JDBC]
    UC --> US[UserAccountService]
    UC --> FS
    FS --> A[Assessment: Rules → Scoring → Decision]
    FS --> R[Spring Data JPA repositories]
    FS --> AR[TransactionAuditRepository / JDBC]
    US --> R
    R --> P[(PostgreSQL)]
    IR --> P
    AR --> P
```

Request DTOs define accepted input; response DTOs define the returned fields. Authenticated company identity is taken from the verified API key or session. Request-body `companyId` on the processing endpoint must match that identity.

## Technology choices

| Technology | Purpose |
| --- | --- |
| Java 21, Spring Boot 4.1.1 | Backend runtime, dependency injection and application configuration |
| Spring Web MVC, Jakarta Validation | HTTP endpoints and request validation |
| Spring Data JPA, Hibernate | Persistence and object/table mapping |
| PostgreSQL, JSONB | Relational integrity and structured assessment details |
| Flyway | Explicit, versioned SQL schema changes |
| Spring Security, BCrypt | Authentication, authorization, sessions, CSRF and password hashing |
| Maven | Dependencies, compilation, tests and executable JAR packaging |
| JUnit 5, Mockito, MockMvc | Unit and HTTP integration testing |
| H2 | Fast, isolated in-memory integration tests |
| Docker, Testcontainers | Disposable PostgreSQL integration-test environment |

## Run locally

Prerequisites: Java 21, Maven (or the included Maven wrapper) and a PostgreSQL database. Docker is required only for the `postgres-tests` profile.

The committed `application.yaml` uses environment variables. Set `DB_URL`, `DB_USERNAME` and `DB_PASSWORD` for your own local database. For example, in PowerShell:

```powershell
$env:DB_URL = "jdbc:postgresql://localhost:5432/fraudguard_db"
$env:DB_USERNAME = "your_database_user"
$env:DB_PASSWORD = "your_database_password"
```

Normal startup uses `spring.jpa.hibernate.ddl-auto=validate` and disables migrations. For a **new, empty local development database**, initialize the schema explicitly:

```powershell
mvn spring-boot:run "-Dspring-boot.run.arguments=--spring.flyway.enabled=true"
```

Stop that process once initialization is complete, then run normally:

```powershell
mvn spring-boot:run
```

For an existing database, back up and verify migration compatibility before enabling Flyway. Do not use `ddl-auto=update`, `create` or `create-drop` on an existing project database. Flyway baseline is deliberately not automatic.

The original development checkout may have an ignored `src/main/resources/application.properties`; its settings can override the YAML configuration. Keep local credentials out of version control.

### Supabase profile (stage 07.1)

`application-supabase.yaml` is opt-in. Normal local startup and the isolated test profile keep their current database configuration. Activating the cloud profile requires these environment variables, with no localhost fallback:

| Variable | Value |
| --- | --- |
| `SUPABASE_DB_HOST` | Exact host from the project's Connect panel; host only, without protocol or credentials |
| `SUPABASE_DB_USERNAME` | PostgreSQL username for the chosen connection mode |
| `SUPABASE_DB_PASSWORD` | Database password, not a Supabase API key or dashboard-user password |
| `SUPABASE_DB_SSLROOTCERT` | Absolute path to the project's downloaded server root certificate |

The profile uses PostgreSQL on port 5432 with a direct connection or session pooler; it is not configured for transaction pooling on port 6543. `sslmode=verify-full` verifies the certificate and hostname. With a session pooler, server-side SSL enforcement must also be checked for the pooler-to-Postgres leg. HikariCP is capped at three connections per application instance; this is a conservative starting limit, not a measured capacity guarantee.

Application tables are planned under a dedicated, non-exposed `fraudguard` schema. Hibernate `default_schema`, JDBC `currentSchema` and Flyway's schema settings all point there. Do not expose this schema through Supabase's Data API; inspect schema/table grants before copying data. Supabase Auth and its autogenerated Data API are not used by this backend integration. Normal cloud startup keeps `ddl-auto=validate`, Flyway disabled and SQL initialization disabled.

Before activating the profile: verify the target project and privileges, back up the local V7 database, test restore/migration in isolation, prepare the target schema and reconcile migration seed records with existing company data. Copy and compare application rows and identity sequences without changing source records or Supabase-managed schemas. Use a migration account for schema setup and a restricted application account for normal operation. Existing V1–V7 files must not be rewritten. A connection check is not proof that the application schema or migration is complete.

After target schema/data preparation and validation, supply the environment variables outside Git and explicitly start with:

```powershell
mvn spring-boot:run "-Dspring-boot.run.profiles=supabase"
```

Do not run this command against the initial empty cloud project yet. A `.env` file is not automatically loaded by Spring Boot. Local and cloud business records are independent; there is no automatic synchronization, dual-write or failover. Keep off-site backups for cloud records. Starting without the cloud profile selects normal local configuration, subject to any explicit environment or command-line overrides.

References: [Supabase connections](https://supabase.com/docs/guides/database/connecting-to-postgres), [Data API security](https://supabase.com/docs/guides/api/securing-your-api), [pooler TLS](https://supabase.com/kb/troubleshooting/pg_stat_ssl-shows-ssl-false-when-connecting-via-the-connection-pooler-59edc3), [JDBC TLS](https://jdbc.postgresql.org/documentation/ssl/).

### First administrator

No default credentials are committed. On a database with no user accounts, set these environment variables and enable the one-time bootstrap:

```powershell
$env:FRAUDGUARD_BOOTSTRAP_EMAIL = "admin@example.com"
$env:FRAUDGUARD_BOOTSTRAP_PASSWORD = "your_long_random_password"
$env:FRAUDGUARD_BOOTSTRAP_COMPANY_ID = "1"
mvn spring-boot:run "-Dspring-boot.run.arguments=--fraudguard.bootstrap-admin=true"
```

Passwords require at least 12 characters and at most 72 UTF-8 bytes. Bootstrap refuses to run after accounts exist. Restart without the flag and remove bootstrap variables from your shell when done. Migrations create demo companies; bootstrap uses an existing active company's ID.

## API overview

Base URL: `http://localhost:8080`.

| Method | Endpoint | Access / purpose |
| --- | --- | --- |
| POST | `/api/v1/transactions/process` | `X-API-Key`; assess and store a transaction |
| GET | `/api/v1/transactions/{id}` | `X-API-Key`; own-company lookup |
| GET | `/api/v1/transactions?page=0&size=10` | `X-API-Key`; own-company pagination |
| GET | `/api/v1/auth/csrf` | Obtain a CSRF token and retain session cookies |
| POST | `/api/v1/auth/login` | Form-urlencoded `email` and `password`, plus CSRF header |
| GET | `/api/v1/auth/me` | Current authenticated user; no password/hash returned |
| POST | `/api/v1/auth/logout` | Session + CSRF; invalidates the session |
| POST | `/api/v1/users` | ADMIN session + CSRF; create an own-company user |
| GET | `/api/v1/dashboard/transactions` | ADMIN/ANALYST session; own-company pagination |
| GET | `/api/v1/dashboard/transactions/{id}` | ADMIN/ANALYST session; own-company lookup |

Processing request:

```json
{
  "companyId": 1,
  "merchantId": "merchant-demo",
  "customerId": "customer-demo",
  "amount": 100000.01
}
```

The response includes `id`, `companyId`, `merchantId`, `customerId`, `amount`, `transactionDate`, `status`, `riskScore`, `assessmentVersion` and `matchedRules`.

Pagination defaults to page 0, size 10, `id DESC`. Page must be non-negative; size must be 1–100.

Dashboard authentication sequence: get CSRF → POST login with `X-CSRF-TOKEN` → renew CSRF after login → call authenticated endpoints. Keep cookies throughout. Session authentication does not replace `X-API-Key` on transaction integration endpoints.

API keys are issued internally by `CompanyApiKeyService.issueKey(companyId)`. This checkpoint intentionally has no public key-issuance endpoint; raw keys are returned at issuance and only their hashes are persisted.

## Tests and build

```powershell
mvn clean compile
mvn test
mvn -Ppostgres-tests verify
mvn package
java -jar target/core-0.0.1-SNAPSHOT.jar
```

The default suite uses in-memory H2 test profiles. Stage 06.3 extends the previous 303 tests with three service checks and five audit integration invocations, for 311 passing default test invocations. The same 27 idempotency/audit HTTP and service integration cases also passed against a disposable local PostgreSQL database, including concurrent requests and rollback. Repeated database runs do not add distinct tests to the default suite's count.

The Docker profile now defines 46 invocations: 19 persistence checks plus the same 27 idempotency/audit checks inherited by `IdempotentTransactionPostgresIT`. The full expanded Docker suite has not been rerun in the current tool environment because engine access was denied. Surefire and Failsafe results are separate suites, recorded under `target/surefire-reports` and `target/failsafe-reports`.

Tests cover amount boundaries, rule/scoring behavior, DTOs, HTTP/JSON responses, schema constraints and migrations, API-key rejection, role restrictions, CSRF, sessions and company isolation. H2 checks complement real PostgreSQL checks.

## Roadmap

| Stage | Scope | Status |
| --- | --- | --- |
| 01 | Transaction API, validation, lookup and pagination | Implemented |
| 02 | Extensible rule engine | Implemented |
| 03 | Scoring, decisions and explanations | Implemented |
| 04 | Assessment persistence and Flyway | Implemented |
| 05 | Companies, isolation, API keys and user roles | Implemented |
| 06 | Idempotency and audit events | Implemented: 06.1 schema, 06.2 idempotency, 06.3 atomic audit writes |
| 07 | Supabase PostgreSQL migration | In progress: 07.1 connection/profile preparation; cloud schema, transfer and app validation pending |
| 08 | ML data analysis, training and evaluation | Planned |
| 09 | React management interface | Planned |
| 10 | Application Docker image and CI | Planned |
| 11 | Deployment and monitoring | Planned |
| 12 | Final documentation and presentation | Planned |

This is an educational graduation project. Current functionality evaluates and records transaction risk; it does not execute bank transfers or provide a trained ML model.
