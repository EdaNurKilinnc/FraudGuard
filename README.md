# FraudGuard

A Java/Spring Boot backend for explainable, rule-based financial transaction risk assessment with company-scoped access controls. Developed as a Computer Engineering graduation project.

The current checkpoint covers stages 01–05: transaction APIs, a rule engine, risk scoring, versioned persistence, company isolation and user authentication. Stage 06.1 adds the SQL schema and tests for idempotency and audit; request replay and automatic audit writes are not yet connected to the HTTP processing flow. Machine learning and the React interface are planned.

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
- Flyway migrations V1–V6 for the existing application, plus the V7 idempotency/audit schema foundation; PostgreSQL JSONB details and Hibernate schema validation.

### Stage 06.1 schema foundation

`V7__create_idempotency_and_audit.sql` defines:

- `idempotency_records`: a unique `(company_id, request_key)`, a SHA-256 request digest, `PROCESSING`/`COMPLETED` state and a completed JSONB response snapshot.
- `transaction_audit_events`: company, transaction, event type and timezone-aware timestamp; one `TRANSACTION_CREATED` event per transaction.
- Composite transaction/company foreign keys to prevent cross-company links.
- CHECK constraints to reject incomplete completed results and inconsistent timestamps.

Keys are defined as 1–128 ASCII letters, digits or `._:-`. Only successful HTTP 200 result snapshots are supported by this initial schema. Processing and result fields will be populated by the next service integration step. No automatic expiry policy is implemented.

V7 was tested on isolated H2 and a disposable local PostgreSQL database. It has not been applied to the existing application database. With normal migrations disabled and no new entity mappings, the existing V6 application remains usable. Existing POST requests still follow their original processing behavior; they do not yet have duplicate-request protection.

## Architecture

```mermaid
flowchart TD
    C[API client] --> K[API-key security chain]
    D[Dashboard client] --> S[Session security chain + CSRF]
    K --> TC[Transaction Controller / DTO validation]
    S --> UC[User / Dashboard Controller]
    TC --> FS[FraudDetectionService]
    UC --> US[UserAccountService]
    UC --> FS
    FS --> A[Assessment: Rules → Scoring → Decision]
    FS --> R[Spring Data JPA repositories]
    US --> R
    R --> P[(PostgreSQL)]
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

The default suite uses in-memory H2 test profiles. Stage 06.1 has 275 passing default test invocations (246 previous tests plus 29 schema tests). The PostgreSQL profile contains 19 test invocations after adding three V7 checks, using a disposable PostgreSQL 15.14 container. The expanded 19-test Docker suite has not yet been rerun in the current tool environment because Docker engine access was denied. V7 migration, constraints, JSONB and rollback were additionally verified in a separate disposable local PostgreSQL database. Surefire and Failsafe results are separate suites, recorded under `target/surefire-reports` and `target/failsafe-reports`.

Tests cover amount boundaries, rule/scoring behavior, DTOs, HTTP/JSON responses, schema constraints and migrations, API-key rejection, role restrictions, CSRF, sessions and company isolation. H2 checks complement real PostgreSQL checks.

## Roadmap

| Stage | Scope | Status |
| --- | --- | --- |
| 01 | Transaction API, validation, lookup and pagination | Implemented |
| 02 | Extensible rule engine | Implemented |
| 03 | Scoring, decisions and explanations | Implemented |
| 04 | Assessment persistence and Flyway | Implemented |
| 05 | Companies, isolation, API keys and user roles | Implemented |
| 06 | Idempotency and audit events | In progress: 06.1 schema/tests complete; service integration next |
| 07 | Supabase PostgreSQL migration | Planned |
| 08 | ML data analysis, training and evaluation | Planned |
| 09 | React management interface | Planned |
| 10 | Application Docker image and CI | Planned |
| 11 | Deployment and monitoring | Planned |
| 12 | Final documentation and presentation | Planned |

This is an educational graduation project. Current functionality evaluates and records transaction risk; it does not execute bank transfers or provide a trained ML model.
