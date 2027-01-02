# Route LMS — Phase 12 Dependency Map, Incremental CI & Compatibility Policy

**Date:** 2026-12-30  
**Current Platform Baseline:** Java 21 (Temurin 21), Spring Boot `3.4.5`, Maven `3.9.x`, `ojdbc11` (`23.5.0.24.07`), `jjwt 0.12.6`, `springdoc 2.8.5`

---

## 1. Inter-Bonus Dependency Graph & Execution Order

```mermaid
flowchart TD
    B7["12.1 Bonus 7: Testcontainers (Oracle + Redis)"] --> B5["12.2 Bonus 5: Last-Seat @Version Concurrency"]
    B7 --> B6["12.3 Bonus 6: Email Notifications (MailHog)"]
    B7 --> B4["12.4 Bonus 4: AI Assistant (Spring AI)"]
    B7 --> B3["12.5 Bonus 3: Separate Auth Service (:8083)"]
    B3 --> B2["12.6 Bonus 2: Refresh Tokens (in Auth Service)"]
    B3 --> B1["12.7 Bonus 1: API Gateway"]
    B4 --> B1
    B6 --> B1
    B2 --> B1
    B5 --> B8["12.8 Final Integration & Acceptance"]
    B1 --> B8
```

### Decision Timing (Preventing Unnecessary Blocking of Phase 12.1)
Phase 12.1 (Testcontainers) is **NOT blocked** by decisions that only apply to later phases:
- **Finalized in 12.1:** Oracle 23ai Free & Redis 7 Testcontainers lifecycle and Maven/CI integration.
- **Finalized in 12.4:** AI provider default (Ollama vs Gemini vs OpenAI) & exact Spring AI BOM version verification.
- **Finalized in 12.5:** JWT signing algorithm (`HS256` vs `RS256` key distribution) & Auth migration cutover verification.
- **Finalized in 12.6:** Refresh token hashing/rotation & reuse-detection policy.
- **Finalized in 12.7:** API Gateway host port mapping & CORS centralization.

---

## 2. Incremental CI Strategy (GitHub Actions)

CI MUST expand **incrementally** as each service is introduced — never add CI jobs for services that do not yet exist in the repository. Every phase must leave the repository buildable and all CI jobs green.

| Phase | Services Tested in CI | CI Jobs Added / Updated |
|---|---|---|
| **12.1 (Testcontainers)** | `lms-service`, `notification-service` ONLY | **COMPLETED** — Real Oracle 23ai Free + Redis 7 Testcontainers ITs covering LMS & Notification (`ddl-auto=validate`, `COHORT_REPORT_VIEW`, CLOBs, constraints, transactions, Redis `courses` cache, full journey) |
| **12.2 (Last-Seat)** | `lms-service`, `notification-service` | **IMPLEMENTED & VERIFIED** — Added `Cohort.version` (`@Version`, `V3` migration), `OPTIMISTIC_FORCE_INCREMENT` + single outer retry, `LastSeatConcurrencyTestcontainersIT` (10-thread Oracle race) and `OracleV3MigrationIT` passing in CI |
| **12.3 (Email)** | `lms-service`, `notification-service` | Existing Notification CI runs Spring Mail / SMTP failure-isolation tests |
| **12.4 (AI Assistant)** | `lms-service`, `notification-service`, **`assistant-service`** | Add `build-assistant-service` job (Maven tests + mocked `ChatClient` + non-root Docker build) |
| **12.5–12.6 (Auth + Refresh)** | + **`auth-service`** | Add `build-auth-service` job (Maven tests + Oracle `AUTH` Testcontainers + non-root Docker build) |
| **12.7 (API Gateway)** | + **`api-gateway`** | Add `build-api-gateway` job (Maven tests + route/security `/internal/**` isolation tests + non-root Docker build) |
| **12.8 (Final Integration)** | **All 5 services** | Validate all 5 builds/Docker images, `docker compose config`, service-to-service contracts, auth/authz, and end-to-end integration workflow |

---

## 3. Dependency & Version Compatibility Validation Policy (Spring Boot 3.4.5)

> **Policy:** No `pom.xml` files are modified in Phase 12.0. Always prefer BOM-managed versions. Do NOT assume compatibility of candidate BOMs (`Spring Cloud`, `Spring AI`) until verified against Maven Central and Spring Boot `3.4.5` at the start of the implementing phase.

| Technology | Target Module(s) | Planned Version / Source | Boot 3.4.5 Compatibility Status | Validation Action & Open Questions |
|---|---|---|---|---|
| **Oracle JDBC (`ojdbc11`)** | `lms`, `notification`, `auth` | `23.5.0.24.07` (managed by Boot `3.4.5`) | **VERIFIED** (already in production POMs) | Keep consistent across all Oracle-backed services |
| **Redis (`spring-boot-starter-data-redis`)** | `lms-service` | Managed by Boot `3.4.5` | **VERIFIED** (already in `lms-service/pom.xml`) | Reuse for atomic Lua rate limiter in 12.4 |
| **Spring Mail (`spring-boot-starter-mail`)** | `notification-service` | Managed by Boot `3.4.5` | **VERIFIED (BOM-MANAGED)** | Add in Phase 12.3; zero version override needed |
| **Testcontainers (`spring-boot-testcontainers`, `oracle-free`, `junit-jupiter`)** | `lms`, `notification`, `auth` | Managed by Boot `3.4.5` (`testcontainers 1.20.x`) | **CANDIDATE — VERIFY IN 12.1** | Confirm `org.testcontainers:oracle-free` artifact coordinates and startup speed on GitHub Actions `ubuntu-latest` in 12.1 |
| **Spring AI (`spring-ai-bom` + model starters)** | `assistant-service` | Candidate: `1.0.0` GA BOM | **CANDIDATE — VERIFY IN 12.4** | Verify exact Spring AI `1.0.x` GA release and starter artifact IDs (`openai`, `ollama`, `vertex-ai-gemini`) against Spring Boot `3.4.5` / Spring Framework `6.2.6` at start of 12.4 |
| **Spring Cloud Gateway (`spring-cloud-dependencies`)** | `api-gateway` | Candidate: `2024.0.x` (Moorgate) BOM | **CANDIDATE — VERIFY IN 12.7** | Verify exact `2024.0.x` patch release compatible with Boot `3.4.5` at start of 12.7; enforce WebFlux-only (never mix `spring-boot-starter-web`) |
