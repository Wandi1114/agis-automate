# Agis Automate

A Power-Automate-style workflow platform: define workflows as JSON via API or UI, wire
connector steps together with expressions, and trigger them manually, on a cron schedule,
or via webhook.

```
┌──────────┐     /api/*      ┌──────────────────┐        ┌────────────┐
│ frontend │ ──────────────▶ │ workflow-service │ ─────▶ │   Redis    │
│  (React) │                 │   (port 8080)    │ enqueue│ runs queue │
└──────────┘                 │  API + triggers  │        └─────┬──────┘
                             └────────┬─────────┘              │ BRPOP
                                      │                        ▼
                                      │              ┌──────────────────┐
                               ┌──────▼─────┐        │  engine-service  │
                               │ PostgreSQL │ ◀───── │   (port 8081)    │
                               │            │  runs/ │ engine+connectors│
                               └────────────┘  steps └──────────────────┘
                                                       │        │
                                              SMTP/IMAP▼        ▼ REST
                                                   Mailpit    Jira/HTTP
```

- **workflow-service** — REST API (workflows, connections, run history), validation,
  cron scheduler, webhook endpoints. Creates `QUEUED` runs and pushes their ids to Redis.
- **engine-service** — pops run ids from Redis, interprets the workflow definition
  (steps, `control.if`, `control.foreach`, `{{…}}` expressions) and executes connector
  steps, persisting every step's input/output for the run drill-down.
- **frontend** — React SPA: workflow editor, live run history with step drill-down,
  connections management.

## Quickstart

Requirements: Java 21, Node 18+, Docker.

```bash
# 1. Infrastructure (PostgreSQL, Redis, Mailpit)
docker compose up -d

# 2. Backend (two terminals)
cd backend
./mvnw -DskipTests install          # first time only
./mvnw -pl workflow-service spring-boot:run
./mvnw -pl engine-service spring-boot:run

# 3. Frontend
cd frontend
npm install
npm run dev                          # http://localhost:5173
```

Mailpit UI (catches all dev email): http://localhost:8025

## Database migrations

Migrations live in `backend/workflow-service/src/main/resources/db/migration` (Flyway).

- **Automatic:** applied on workflow-service startup.
- **Manual trigger:**
  ```bash
  cd backend
  ./mvnw -DskipTests install            # once, so agis-common resolves
  ./mvnw -pl workflow-service flyway:migrate
  ```
  Override the target database with `-Dflyway.url=... -Dflyway.user=... -Dflyway.password=...`.

engine-service never runs migrations (`spring.flyway.enabled: false`); the schema is
owned by workflow-service.

## Defining a workflow

The request body of `POST /api/workflows` *is* the definition document:

```json
{
  "name": "escalate-errors",
  "trigger": { "type": "cron", "expression": "0 */15 * * * *" },
  "steps": [
    { "id": "fetch", "type": "http.request",
      "inputs": { "method": "GET", "url": "https://api.example.com/errors" } },
    { "id": "check", "type": "control.if",
      "condition": "{{steps.fetch.body.count}} > 0",
      "then": [
        { "id": "each", "type": "control.foreach", "items": "{{steps.fetch.body.errors}}",
          "steps": [
            { "id": "ticket", "type": "jira.createIssue", "connection": "my-jira",
              "inputs": { "project": "OPS", "summary": "Error: {{item.message}}" } } ] },
        { "id": "notify", "type": "email.send", "connection": "team-mail",
          "inputs": { "to": "ops@agis.com", "subject": "{{steps.fetch.body.count}} new errors" } }
      ],
      "else": [] }
  ]
}
```

**Expressions:** `{{trigger.…}}` (webhook payload / manual run body), `{{steps.<id>.…}}`
(any earlier step's output, with array indexes like `errors[0].message`), and inside a
foreach, `{{item.…}}` / `{{index}}`. Conditions support `==, !=, >, <, >=, <=, contains`
combined with `&&` / `||`.

**Triggers:** `manual` (`POST /api/workflows/{id}/run`), `cron` (Spring cron expression),
`webhook` (a token URL is generated; shown in the UI and the workflow response).

## Connectors

| Step type | Connection | Inputs |
|---|---|---|
| `http.request` | HTTP (optional: baseUrl, headers) | method, url, headers, body → `{status, headers, body}`; non-2xx is data, branch on `status` |
| `email.send` | SMTP `{host, port, username?, password?, tls?, from?}` | to, cc, subject, body, html |
| `email.readInbox` | IMAP `{host, port, username, password, ssl?}` | folder, limit, unreadOnly → array of `{from, subject, body, date}` |
| `jira.createIssue` | JIRA `{siteUrl, email, apiToken}` | project, issueType, summary, description |
| `jira.searchIssues` | JIRA | jql, maxResults → `{issues: [...]}` |
| `jira.addComment` | JIRA | issueKey, body |
| `json.parse` | — | content (JSON string or object), schema (optional, JSON-Schema subset: type/properties/items/required) → the parsed value itself; in the editor, paste a sample payload to generate the schema and the structure is offered in the expression picker |
| `control.if` | — | condition, then[], else[] |
| `control.foreach` | — | items (array expression), steps[] |

Connections are created once (`POST /api/connections` or the UI) and referenced by name;
secrets are redacted in every API response.

> Mailpit has no IMAP server — `email.readInbox` is covered by GreenMail in unit tests;
> point it at a real IMAP account to use it.

## API reference

| Endpoint | Purpose |
|---|---|
| `POST /api/workflows` · `PUT /{id}` · `PATCH /{id}` (`{"enabled": bool}`) · `GET [/{id}]` · `DELETE /{id}` | Workflow CRUD (definitions validated on save) |
| `POST /api/workflows/{id}/run` | Manual trigger → `202 {runId}` |
| `POST /api/hooks/{workflowId}/{token}` | Webhook trigger (payload becomes `trigger` data) |
| `GET /api/runs?workflowId=` · `GET /api/runs/{id}` | Run history; detail includes every step's input/output |
| `POST /api/connections` · `GET` · `DELETE /{name}` | Credential management |
| `GET /api/connectors` | Available step types + expected inputs |

## Development

```bash
cd backend && ./mvnw test        # 34 tests: engine, validator, connectors (WireMock/GreenMail)
cd frontend && npm run build     # type-check + production build
```

Design docs: `docs/superpowers/specs/`, implementation plan: `docs/superpowers/plans/`.
Workflow design guide (for workflow authors): `docs/workflow-design-guide.md`.
