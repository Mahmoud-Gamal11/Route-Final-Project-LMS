# Route LMS — Local Docker Deployment Setup Guide

This guide explains how to prepare and run the **Route LMS** Docker Compose stack locally on a workstation that already has a native **Oracle AI Database Free** listener running on host port `1521`.

> **Safety Notice:** Follow this guide strictly with the local Compose override file (`docker-compose.local.yml`) so your existing local Oracle listener on port `1521` remains completely untouched.

---

## A. Prerequisites

Before running the containerized stack locally, ensure your workstation has:

- **Docker Desktop** (configured with the **WSL2** backend on Windows)
- **WSL2** enabled with sufficient allocated resources (8 GB+ RAM recommended for Oracle Free + Redis + both Spring Boot services)
- **Docker Compose v2.24+ / v5.x** (supports the Compose Specification `!override` YAML tag; verified on Docker Compose `v5.8.1`)
- **Java 21 JDK** (required only if you also run Maven builds or Spring Boot services directly outside Docker)
- **Internet access** on first startup to pull base images (`gvenzl/oracle-free:23-slim-faststart`, `redis:7-alpine`, `maven:3.9.9-eclipse-temurin-21`, `eclipse-temurin:21-jre-alpine`) and Maven dependencies during image builds

---

## B. Local Oracle Coexistence (Port 1521 vs Port 1522)

The tracked base `docker-compose.yml` publishes `oracle-db` on `127.0.0.1:1521:1521` for clean hosts and CI environments where port `1521` is free.

On a developer workstation where a local Oracle Database (e.g., Oracle 26ai Free Windows service) already binds to host port `1521`, publishing Docker Oracle on `1521` causes a host port conflict. Instead of modifying the tracked `docker-compose.yml` or stopping your local Oracle listener, create an **untracked, local-only** override file named `docker-compose.local.yml` in the repository root:

```yaml
services:
  oracle-db:
    ports: !override
      - "127.0.0.1:1522:1521"
```

> **Why `!override` is mandatory:** By default, Docker Compose **merges** list fields such as `ports` across multiple Compose files. Without `!override`, Compose would publish **both** `127.0.0.1:1521:1521` and `127.0.0.1:1522:1521`, and the conflict on port `1521` would remain. Using `ports: !override` replaces the list completely so only `127.0.0.1:1522:1521` is published.

### Port & Network Topology

| Component | Host Access (from Windows) | Docker Internal Access (`route-lms-net`) |
| :--- | :--- | :--- |
| Existing local Oracle 26ai | `localhost:1521` (untouched) | Not part of Docker network |
| Docker Oracle 23ai (`oracle-db`) | `127.0.0.1:1522` | `oracle-db:1521` |
| Redis (`redis`) | `127.0.0.1:6379` | `redis:6379` |
| `lms-service` | `localhost:8080` | `lms-service:8080` |
| `notification-service` | `localhost:8081` | `notification-service:8081` |

### Key Coexistence Rules

1. **Existing local Oracle stays on `localhost:1521`:** Never stop, restart, reconfigure, or change the port of your local Windows Oracle listener.
2. **Docker Oracle is exposed only on loopback `127.0.0.1:1522`:** It is not bound to `0.0.0.0` (all network interfaces).
3. **Containers still connect to `oracle-db:1521`:** Inside the Docker bridge network `route-lms-net`, both `lms-service` and `notification-service` continue using `jdbc:oracle:thin:@//oracle-db:1521/FREEPDB1`. Do **not** change internal container JDBC URLs to port `1522`.
4. **Host DB tools (SQL Developer / SQL\*Plus):** Connect to your existing local Oracle on `localhost:1521` (`FREEPDB1`), and connect to Docker Oracle on `localhost:1522` (`FREEPDB1`).

---

## C. Safe Compose Commands

### 1. Read-Only Configuration Validation (Safe — Starts No Containers)

Validate the merged YAML syntax and configuration without starting or changing any Docker resources:

```bash
docker compose -f docker-compose.yml -f docker-compose.local.yml config --quiet
```

Inspect the final merged Oracle port mapping **without exposing `.env` secrets** (do not print raw `docker compose config`, as it interpolates environment variables):

**PowerShell (Windows):**
```powershell
$cfg = docker compose -f docker-compose.yml -f docker-compose.local.yml config --format json | ConvertFrom-Json
$cfg.services.'oracle-db'.ports | Select-Object host_ip, published, target, protocol
```

**Bash / WSL2 (with `jq`):**
```bash
docker compose -f docker-compose.yml -f docker-compose.local.yml config --format json \
  | jq '.services["oracle-db"].ports'
```

Expected output: **exactly one** mapping — `host_ip: 127.0.0.1`, `published: "1522"`, `target: 1521`, `protocol: tcp` — with **no** host port `1521` entry remaining.

### 2. Future Runtime & Lifecycle Commands (`FUTURE / NOT EXECUTED`)

> **Status: FUTURE / NOT EXECUTED** — Do not execute these commands during preparation-only phases. Run them only when you are ready to start the local Docker stack (Phase 2+).

```bash
# FUTURE / NOT EXECUTED — Start infrastructure first (Oracle on 127.0.0.1:1522 + Redis on 127.0.0.1:6379)
docker compose -f docker-compose.yml -f docker-compose.local.yml up -d oracle-db redis

# FUTURE / NOT EXECUTED — Check container health
docker compose -f docker-compose.yml -f docker-compose.local.yml ps

# FUTURE / NOT EXECUTED — Build and start the full stack (Oracle, Redis, lms-service, notification-service)
docker compose -f docker-compose.yml -f docker-compose.local.yml up -d --build

# FUTURE / NOT EXECUTED — Safely stop containers WITHOUT deleting database or Redis volumes
docker compose -f docker-compose.yml -f docker-compose.local.yml stop
```

---

## D. Data Persistence & Named Volumes

`docker-compose.yml` defines two Docker **named volumes** managed by Docker Engine:

| Named Volume | Container Mount Path | Purpose |
| :--- | :--- | :--- |
| `oracle_data` | `/opt/oracle/oradata` | Persists Oracle 23ai Free datafiles (`FREEPDB1`, `LMS` schema, `NOTIFY` schema) across container restarts |
| `redis_data` | `/data` | Persists Redis data across container restarts |

### How Database Initialization Scripts Work

`docker-compose.yml` mounts `./database/init` read-only into `/container-entrypoint-initdb.d:ro`:

1. `01-create-users.sql` — creates isolated `lms` and `notify` users inside `FREEPDB1`.
2. `02-lms-schema.sql` — creates all 11 LMS tables (including `cohorts.version`), constraints, and indexes.
3. `03-notification-schema.sql` — creates `notify.notifications` (`user_id` scalar, no cross-schema FK) and its index.
4. `04-report-view.sql` — creates `lms.cohort_report_view`.

These scripts run **only once**, when `oracle-db` initializes an **empty** `oracle_data` volume. Subsequent restarts reuse the existing database inside `oracle_data`. For existing databases that require schema evolution, apply the versioned scripts under `database/migrations/` (see [docs/DEPLOYMENT.md](../DEPLOYMENT.md)).

### Why `docker compose down -v` Is Dangerous

- `docker compose stop` stops containers and keeps both containers and named volumes intact.
- `docker compose down` stops and removes containers/networks, while **preserving** `oracle_data` and `redis_data`.
- **`docker compose down -v` permanently deletes all named volumes (`oracle_data` and `redis_data`), wiping every database table, user, cohort, submission, certificate, notification, and cached entry.** Never pass `-v` unless you intentionally want a full destructive reset of your local Docker database.

---

## E. Local Secrets & Environment Configuration

1. Create your local `.env` manually from the tracked safe template:
   ```bash
   cp .env.example .env
   ```
   (PowerShell: `Copy-Item .env.example .env`)
2. Edit `.env` locally with your own development values. **Never commit `.env`** and **never paste real passwords, JWT secrets, or API keys into documentation, pull requests, or logs**.
3. Verify `.gitignore` protects local-only files before staging changes:
   ```bash
   git check-ignore -v .env docker-compose.local.yml
   ```
4. **Development fallbacks are strictly for local dev/CI:** `docker-compose.yml` and `.env.example` contain development-only fallback values matching `database/init/01-create-users.sql`. Never deploy those values outside local development. Both `lms-service` and `notification-service` include startup fail-fast validation that refuses to boot under `SPRING_PROFILES_ACTIVE=prod` if any credential matches a development default.
