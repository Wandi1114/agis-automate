# Agis Automate — Workflow Engine Microservice Design

**Date:** 2026-07-11
**Status:** Approved

## Overview

Agis Automate is a backend microservice, in the spirit of Microsoft Power Automate, that lets clients define and run workflows via a REST API. A workflow is a JSON document describing a sequence of steps; each step is either a **connector action** (HTTP request, Email send/read, Jira operation) or a **control step** (if/else, for-each). Steps pass data to each other through `{{...}}` expressions resolved against a run context. Workflows are triggered manually, on a cron schedule, or by inbound webhook.

## Stack & Infrastructure

- **Java 21, Spring Boot 3, Maven** (replaces the bare IntelliJ scaffold)
- **PostgreSQL** for persistence, run via **docker-compose.yml** in the repo
- **Mailpit** (fake SMTP/IMAP mail catcher with web UI) in the same compose file for safe email testing; real providers are a connection-config change
- **Flyway** for schema migrations, **JPA/Hibernate** for data access

## Package Layout (one purpose per module)

| Package | Purpose |
|---|---|
| `api` | REST controllers + request/response DTOs |
| `workflow` | Workflow definition model + validation |
| `engine` | Interpreter: `WorkflowRunner`, `RunContext`, `ExpressionResolver`, `StepExecutor` |
| `connector` | `Connector` interface, registry, and `http` / `email` / `jira` implementations |
| `connection` | Named credential storage and lookup |
| `trigger` | Cron scheduler registration + webhook dispatch |

## Data Model

| Table | Columns (essence) |
|---|---|
| `workflow` | id, name, enabled, trigger config, definition (JSONB), webhook token (when webhook-triggered), timestamps |
| `workflow_run` | id, workflow_id, status (RUNNING / SUCCEEDED / FAILED), trigger payload (JSONB), started_at, finished_at, error |
| `step_run` | id, workflow_run_id, step id, connector type, status, input snapshot (JSONB), output snapshot (JSONB), error, timestamps |
| `connection` | id, unique name, type (SMTP / IMAP / JIRA / HTTP), config incl. secrets (JSONB) |

`step_run` provides the Power-Automate-style run drill-down: every executed step with its resolved inputs and outputs.

## Workflow Definition Format

```json
{
  "name": "escalate-errors",
  "trigger": { "type": "cron", "expression": "0 */15 * * * *" },
  "steps": [
    { "id": "fetchLogs", "type": "http.request",
      "inputs": { "method": "GET", "url": "https://api.example.com/errors" } },
    { "id": "check", "type": "control.if",
      "condition": "{{steps.fetchLogs.body.count}} > 0",
      "then": [
        { "id": "eachError", "type": "control.foreach",
          "items": "{{steps.fetchLogs.body.errors}}",
          "steps": [
            { "id": "ticket", "type": "jira.createIssue", "connection": "my-jira",
              "inputs": { "project": "OPS", "summary": "Error: {{item.message}}" } }
          ] },
        { "id": "notify", "type": "email.send", "connection": "team-mail",
          "inputs": { "to": "ops@agis.com", "subject": "{{steps.fetchLogs.body.count}} new errors" } }
      ],
      "else": []
    }
  ]
}
```

- Trigger types: `manual`, `cron` (Spring cron expression), `webhook`.
- Control steps nest child step lists (`then` / `else` / `steps`), giving branching and loops without a graph structure — a simplified take on the Logic Apps definition language.
- Validation on save: step ids unique within the workflow, connector types known to the registry, referenced connections exist, cron expression parses.

## Execution Engine

Runs execute **asynchronously** on a bounded thread pool; trigger endpoints return `202 Accepted` with a run id, and clients poll run status.

1. **`WorkflowRunner`** — creates the `workflow_run` row, builds the `RunContext`, executes the top-level step list, finalizes status. A run is always finalized (never left RUNNING) even on unexpected exceptions.
2. **`RunContext`** — resolvable state: `trigger` (payload/input), `steps.<id>` (completed step outputs), and `item` / `index` inside for-each bodies. Loop iterations use nested scopes so they don't clobber each other.
3. **`ExpressionResolver`** — resolves `{{path}}` templates via JsonPath-style navigation (`steps.x.body.errors[0].message`). Conditions support `==, !=, >, <, >=, <=, contains` combined with `&&` / `||`. Intentionally not a full scripting language.
4. **`StepExecutor`** — control steps recurse into child lists; connector steps resolve inputs, look up the connector by `type` in the registry, execute, and persist a `step_run` with input/output snapshots. A step failure stops the run and marks it FAILED.

## Connector Contract

```java
public interface Connector {
    String type();                                   // e.g. "jira.createIssue"
    JsonNode execute(JsonNode inputs, Connection connection) throws ConnectorException;
}
```

Connectors take resolved-JSON inputs, return JSON output that lands in the run context. The registry maps `type` → Spring bean; new connectors require one class and zero engine changes.

### v1 Actions

| Connector | Action | Notes |
|---|---|---|
| HTTP | `http.request` | method, url, headers, body → status, headers, parsed body. Optional connection supplies base URL + auth header |
| Email | `email.send` | SMTP: to, cc, subject, body (text/html) |
| Email | `email.readInbox` | IMAP: fetch unread or latest N → array of {from, subject, body, date}; pairs with for-each |
| Jira | `jira.createIssue` | Jira Cloud REST v3; project, issue type, summary, description |
| Jira | `jira.searchIssues` | JQL search → array of issues |
| Jira | `jira.addComment` | issue key + body |

**Connections** (named credentials in DB): SMTP (host/port/user/password/tls), IMAP (host/port/user/password), JIRA (siteUrl/email/apiToken), HTTP (baseUrl/headers). Steps reference connections by name; secrets never appear in workflow definitions and are redacted in API reads.

## REST API

| Endpoint | Purpose |
|---|---|
| `POST /api/workflows`, `PUT /api/workflows/{id}`, `GET /api/workflows[/{id}]`, `DELETE /api/workflows/{id}` | Workflow CRUD with save-time validation |
| `POST /api/workflows/{id}/run` | Manual trigger; optional JSON body becomes `trigger` data; returns 202 + run id |
| `POST /api/hooks/{workflowId}/{token}` | Webhook trigger; token generated per workflow; payload becomes `trigger` data |
| `GET /api/runs?workflowId=`, `GET /api/runs/{id}` | Run history; detail includes all step runs |
| `POST /api/connections`, `GET /api/connections`, `DELETE /api/connections/{name}` | Credential management (secrets redacted on read) |
| `GET /api/connectors` | Available connector types + expected inputs (self-documenting) |

## Triggers

- **Manual:** run endpoint above.
- **Cron:** on startup and on workflow create/update/delete, cron-triggered workflows are (re)registered with Spring `TaskScheduler`. The `enabled` flag pauses without deleting.
- **Webhook:** per-workflow random token in the URL; unknown token → 404.

## Error Handling

- Save-time validation errors → `400` with field-level messages.
- Connector failures carry downstream detail (e.g. Jira's error body) into `step_run.error`.
- Expression failures (missing step reference, bad path) fail the step with a clear message.
- Any failure finalizes the run as FAILED; runs are never left dangling.

## Testing

- **Unit:** expression resolver and engine (branching, for-each, data passing, failure paths) using a fake connector — no I/O.
- **Connector:** WireMock-backed tests for HTTP and Jira connectors.
- **Integration (end-to-end):** Testcontainers Postgres + Mailpit; create a workflow via API, trigger it, assert run history and that Mailpit received the email.

## Explicitly Out of Scope (v2 candidates)

- Per-step retry policies
- API authentication (single-user local service in v1)
- Additional connectors (Slack, Teams, …)
- A frontend/designer UI
- Parallel step execution within a run
