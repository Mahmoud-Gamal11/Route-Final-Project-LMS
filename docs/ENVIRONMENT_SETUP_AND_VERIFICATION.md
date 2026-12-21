# Environment Setup & Verification Guide

**Project:** Route LMS Backend (`lms-service` + `notification-service`)  
**Stack:** Java 21, Spring Boot 3.4.5, Maven 3.9+, Oracle AI Database 26ai Free (`FREEPDB1`), Redis 7, Docker Compose.

---

## 1. Prerequisites & Tooling

- **Java:** JDK 21 (Temurin 21 verified locally: `21.0.12`).
- **Maven:** Apache Maven 3.9+ (3.9.16 verified locally).
- **Database:** Oracle AI Database 26ai Free (local) or `gvenzl/oracle-free:23-slim-faststart` (Docker Compose), PDB `FREEPDB1`, isolated users `LMS` and `NOTIFY`.
- **Cache:** Redis 7 (`localhost:6379` locally, `redis:6379` in Docker Compose).
- **Containers (Optional for local dev):** Docker Desktop / Docker Engine + Docker Compose v2.

## 2. Required Environment Variables

Copy `.env.example` to `.env` (never commit `.env` or real secrets):

| Variable | Used By | Example Placeholder |
|---|---|---|
| `ORACLE_SYS_PASSWORD` | Docker Oracle init | `<YOUR_ORACLE_SYS_PASSWORD>` |
| `ORACLE_HOST` / `ORACLE_PORT` / `ORACLE_PDB` | Both services | `localhost` / `1521` / `FREEPDB1` |
| `LMS_DB_USER` / `LMS_DB_PASSWORD` | `lms-service` | `lms` / `<YOUR_LMS_DB_PASSWORD>` |
| `NOTIFY_DB_USER` / `NOTIFY_DB_PASSWORD` | `notification-service` | `notify` / `<YOUR_NOTIFY_DB_PASSWORD>` |
| `REDIS_HOST` / `REDIS_PORT` | `lms-service` | `localhost` / `6379` |
| `JWT_SECRET` | Both services | `<BASE64_256_BIT_SECRET>` |
| `JWT_ACCESS_EXPIRATION_MS` | `lms-service` | `3600000` (60 minutes) |
| `INTERNAL_API_KEY` | Both services | `<SHARED_INTERNAL_API_KEY>` |
| `NOTIFICATION_SERVICE_URL` | `lms-service` | `http://localhost:8081` (or `http://notification-service:8081` in Docker) |
| `LMS_PORT` / `NOTIFICATION_PORT` | Services | `8080` / `8081` |
| `CORS_ALLOWED_ORIGINS` | Both services | `http://localhost:3000` |

## 3. Oracle Schema Initialization & Migration

Run the canonical scripts in order against `FREEPDB1` (automatically mounted by Docker Compose at `/container-entrypoint-initdb.d:ro`):
1. `database/init/01-create-users.sql` — creates `LMS` and `NOTIFY` users with isolated grants.
2. `database/init/02-lms-schema.sql` — creates all 10 LMS entities + `course_tags` (`assignments.max_score NUMBER(10)`, `submissions.score`/`final_score NUMBER(12,2)`).
3. `database/init/03-notification-schema.sql` — creates `notifications` in `NOTIFY` schema (`user_id NUMBER(19)`, no cross-schema FK).
4. `database/init/04-report-view.sql` — creates `cohort_report_view` in `LMS` schema.

### Non-Destructive Migration for Pre-Hardening Local Oracle Databases
If your local `LMS` schema was initialized before PR #5 (when `submissions.score` / `final_score` were `NUMBER(5,2)`), run once as `LMS` (or `SYSDBA` in `FREEPDB1`):
```sql
ALTER SESSION SET CONTAINER = FREEPDB1;
ALTER TABLE lms.submissions MODIFY (score NUMBER(12,2), final_score NUMBER(12,2));
```

## 4. Startup Order

1. Start **Oracle Database** (`FREEPDB1` open and healthy).
2. Start **Redis** (`6379`, `redis-cli ping` → `PONG`).
3. Start **`notification-service`** (port `8081`, `SPRING_PROFILES_ACTIVE=dev`, `ddl-auto=validate`).
4. Start **`lms-service`** (port `8080`, `SPRING_PROFILES_ACTIVE=dev`, `ddl-auto=validate`).

Or via Docker Compose:
```bash
docker compose up --build
```

## 5. Verification Commands

### Automated Tests & Packaging (Executed & Verified)
```bash
# LMS Service (225 tests)
cd lms-service && mvn clean test -B && mvn package -DskipTests -B

# Notification Service (3 tests)
cd notification-service && mvn clean test -B && mvn package -DskipTests -B
```

### Live Runtime Checks (Manual — When Local Services Are Running)
- Swagger UI (`lms-service`): `http://localhost:8080/swagger-ui.html`
- OpenAPI JSON (`lms-service`): `http://localhost:8080/v3/api-docs`
- Swagger UI (`notification-service`): `http://localhost:8081/swagger-ui.html`
- Public Course Listing: `GET http://localhost:8080/api/v1/courses`

## 6. Executed vs. Unexecuted Checks (Honest Status)

| Check | Status | Environment |
|---|---|---|
| `lms-service` `mvn clean test -B` (225/225) | **EXECUTED — PASS** | Local Windows (Java 21 / Maven 3.9.16, H2 Oracle-mode) + GitHub Actions |
| `notification-service` `mvn clean test -B` (3/3) | **EXECUTED — PASS** | Local Windows + GitHub Actions |
| `route-lms-service:ci` & `route-notification-service:ci` Docker image builds | **EXECUTED — PASS** | GitHub Actions Ubuntu Linux (`#50861104776`) |
| Live Oracle 26ai Free (`ddl-auto=validate` on `NUMBER(10)`/`NUMBER(12,2)`) | **NOT EXECUTED HERE** | Requires running local Oracle instance |
| Live Redis (`localhost:6379`) caching | **NOT EXECUTED HERE** | Requires running local Redis instance |
| Local `docker compose up` full stack | **NOT EXECUTED HERE** | Local `docker` CLI not installed |

## 7. Troubleshooting

- **`ORA-01017: invalid username/password`:** Ensure `LMS_DB_PASSWORD` / `NOTIFY_DB_PASSWORD` match the passwords set in `FREEPDB1`.
- **Hibernate `SchemaManagementException` on startup:** Confirm `02-lms-schema.sql` and the `NUMBER(12,2)` `ALTER TABLE` migration have been applied; never disable `ddl-auto=validate`.
- **`javac` not recognized on Windows PowerShell:** Set `$env:JAVA_HOME` to JDK 21 and prepend `$env:JAVA_HOME\bin` and Maven `bin` to `$env:Path`.
