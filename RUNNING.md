# Running Agis Automate

Step-by-step guide to run the backend services and the frontend locally.

## Prerequisites

| Tool | Version | Check with |
|---|---|---|
| Java (JDK) | 21 | `java -version` |
| Node.js | 18+ | `node -v` |
| Docker + Docker Compose | any recent | `docker compose version` |

No Maven install is needed — the repo ships the Maven wrapper (`./mvnw`).

## 1. Start the infrastructure (Docker)

The backend needs PostgreSQL, Redis, and Mailpit (a dev SMTP server). All three are defined in `docker-compose.yml`:

```bash
cd agis-automate
docker compose up -d
```

Wait until the containers are healthy:

```bash
docker compose ps
```

| Service | Container | Port(s) | Purpose |
|---|---|---|---|
| PostgreSQL 16 | `agis-postgres` | 5432 | Workflow/run storage (db `agis`, user `agis`, password `agis`) |
| Redis 7 | `agis-redis` | 6379 | Run queue between the two backend services |
| Mailpit | `agis-mailpit` | 1025 (SMTP), 8025 (Web UI) | Catches all dev email — UI at http://localhost:8025 |

## 2. Run the backend

The backend is a Maven multi-module project with two Spring Boot services:

- **workflow-service** (port **8080**) — REST API, validation, cron scheduler, webhooks. Runs the Flyway database migrations on startup.
- **engine-service** (port **8081**) — pops queued runs from Redis and executes the workflow steps.

### First time only: install the shared module

`agis-common` must be installed to your local Maven repo before either service can run:

```bash
cd agis-automate/backend
./mvnw -DskipTests install
```

### Start the services (two terminals)

**Terminal 1 — workflow-service:**

```bash
cd agis-automate/backend
./mvnw -pl workflow-service spring-boot:run
```

**Terminal 2 — engine-service:**

```bash
cd agis-automate/backend
./mvnw -pl engine-service spring-boot:run
```

Start workflow-service first — it owns the database schema and applies migrations; engine-service never runs migrations.

**Verify:** `curl http://localhost:8080/api/connectors` should return the list of available step types.

### Configuration (optional)

Both services default to the Docker services on localhost. Override with environment variables if needed:

| Variable | Default |
|---|---|
| `AGIS_DB_HOST` / `AGIS_DB_PORT` | `localhost` / `5432` |
| `AGIS_DB_NAME` | `agis` |
| `AGIS_DB_USER` / `AGIS_DB_PASSWORD` | `agis` / `agis` |
| `AGIS_REDIS_HOST` / `AGIS_REDIS_PORT` | `localhost` / `6379` |

## 3. Run the frontend

React + Vite SPA. The dev server proxies all `/api/*` requests to workflow-service on port 8080, so no CORS setup is needed.

```bash
cd agis-automate/frontend
npm install        # first time only
npm run dev
```

Open **http://localhost:5173**.

## Everything at a glance

| What | URL |
|---|---|
| Frontend (UI) | http://localhost:5173 |
| workflow-service API | http://localhost:8080/api |
| engine-service | http://localhost:8081 |
| Mailpit (dev email inbox) | http://localhost:8025 |

## Stopping

- Backend / frontend: `Ctrl+C` in each terminal.
- Infrastructure: `docker compose down` (add `-v` to also delete the PostgreSQL data volume).

## Troubleshooting

- **`Could not resolve dependencies for ... agis-common`** — run the one-time install: `cd backend && ./mvnw -DskipTests install`.
- **workflow-service fails on startup with a connection error** — PostgreSQL or Redis isn't up yet; check `docker compose ps` and container health.
- **Port already in use** — something else is on 8080/8081/5173/5432/6379; stop it or override the port (`--server.port=…` for the backend, `server.port` in `frontend/vite.config.ts` for the frontend).
- **Runs stay `QUEUED` forever** — engine-service isn't running; start it in a second terminal.
- **Emails don't arrive** — dev email is captured by Mailpit, not delivered; check http://localhost:8025.

## Running tests / production build

```bash
cd backend && ./mvnw test        # backend test suite (engine, validator, connectors)
cd frontend && npm run build     # type-check + production build (output in frontend/dist)
```
