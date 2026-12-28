# Route LMS — Phase 11.5 Docker Compose & Deployment Hardening Report

**Date:** 2026-12-28  
**Files Audited:** `docker-compose.yml`, `lms-service/Dockerfile`, `notification-service/Dockerfile`, `.github/workflows/ci.yml`, `.env.example`

---

## 1. Docker & Compose Audit Checklist

| Check | Status | Evidence |
|---|---|---|
| Multi-stage Dockerfiles (`maven:3.9.9-eclipse-temurin-21` → `eclipse-temurin:21-jre-alpine`) | **PASS** | Both `lms-service/Dockerfile` and `notification-service/Dockerfile` |
| Non-root container user | **PASS** | `addgroup -S app && adduser -S app -G app` + `USER app` in both Dockerfiles |
| Exposed ports (`8080`, `8081`, `1521`, `6379`) | **PASS** | Configured in Dockerfiles and `docker-compose.yml` |
| Health checks & `depends_on` readiness | **PASS** | `oracle-db` (`healthcheck.sh`, 45s start period), `redis` (`redis-cli ping`); `lms-service` waits for both `service_healthy`; `notification-service` waits for `oracle-db` `service_healthy` |
| Persistent volumes & isolated bridge network | **PASS** | `oracle_data`, `redis_data`, `route-lms-net` (`driver: bridge`) |
| Secrets safety | **PASS** | Required env vars (`ORACLE_SYS_PASSWORD`, `LMS_DB_PASSWORD`, `NOTIFY_DB_PASSWORD`, `JWT_SECRET`, `INTERNAL_API_KEY`) use `${VAR:?required}`; `.env` is gitignored |
| `docker compose config` validation | **PASS** | Executed locally with Docker Compose v5.8.1 → `COMPOSE_CONFIG_EXIT=0` |
| Docker image builds (`lms-service`, `notification-service`) | **PASS** | Verified in GitHub Actions CI (`build-lms-service` and `build-notification-service`) |

---

## 2. Runtime Verification Status & Environment Limitation

- **Verified Locally:** Docker Desktop `29.10.2`, Docker Compose `v5.8.1`, `docker compose config --quiet` (exit 0), `redis:7-alpine` container runtime (`PING`/`SET`/`TTL`/`DEL`).
- **Not Executed Locally (`docker compose up --build` full stack):** Port `1521` on this workstation is actively occupied by the local Oracle AI Database 26ai Free Windows service (`ORACLE_1521=True`). Starting Docker's `oracle-db` container bound to `1521:1521` without stopping the local Oracle service causes a host port conflict.
- **Cloud Deployment (Task 13, PDF p. 14):** **NOT DEPLOYED** — no cloud VM (Oracle Cloud / AWS EC2) or hosting credentials are available in this environment. No public Swagger URL is fabricated.

### Reproducible Full-Stack Docker Compose Startup (On Any Clean Host or After Stopping Local Oracle)
```bash
cp .env.example .env
# Edit .env with strong passwords and JWT_SECRET (>= 32 chars)
docker compose up --build -d
docker compose ps
# Verify Swagger UI:
# http://localhost:8080/swagger-ui.html
# http://localhost:8081/swagger-ui.html
```
