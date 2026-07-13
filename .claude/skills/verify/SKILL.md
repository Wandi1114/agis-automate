---
name: verify
description: Build, launch, and drive Agis Automate end-to-end to verify a change at its real surface (API or designer UI).
---

# Verifying Agis Automate changes

## Prerequisites
Docker infra must be healthy (usually already running):
```bash
cd agis-automate && docker compose up -d && docker compose ps
```

## Build & launch (backend surface)
```bash
cd agis-automate/backend
./mvnw -q -DskipTests install                       # needed whenever agis-common changed
./mvnw -q -pl workflow-service spring-boot:run &    # port 8080 — up in ~15s
./mvnw -q -pl engine-service spring-boot:run &      # port 8081 — watch log for "Run queue listener started"
```
Readiness probe: `curl http://localhost:8080/api/connectors` returns 200.

## Drive a workflow through the engine
1. `POST /api/workflows` — the body *is* the definition (name, trigger, steps). Returns the id.
2. `POST /api/workflows/{id}/run` with a JSON body → that body becomes `{{trigger.…}}`. Returns `{runId}`.
3. Wait ~2–3s, then `GET /api/runs/{runId}` — includes every step's resolved input, output, and error.
4. Clean up: `DELETE /api/workflows/{id}`.

Validation errors surface at save time as `{"errors": [{field, message}]}` with HTTP 400.

## Designer UI surface
```bash
cd agis-automate/frontend && npm run dev   # http://localhost:5173, proxies /api to 8080
```
Editor route: `/workflows/new` (BrowserRouter, not hash). Useful selectors:
`.palette-group` / `.palette-item` (click inserts a step), `.inspector`,
`.expr-picker-btn` ("⚡ Insert") → `.expr-panel` with `.expr-row-label` rows,
canvas step nodes are clickable by their step id text.

Playwright is not a project dep — install it in a scratch dir, not in frontend/.

## Gotchas
- Stop services with `pkill -f "spring-boot:run"` / `pkill -f vite` when done (they exit 144 — that's the kill, not a crash).
- engine-service never runs migrations; workflow-service owns the schema.
- Test workflows left behind pollute the runs list — delete them.
