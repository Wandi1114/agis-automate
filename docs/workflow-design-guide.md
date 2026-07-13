# Agis Automate — Workflow Design Guide

This guide is for workflow designers. It explains how to think about, structure, and
build workflows on Agis Automate using the available connectors — **Jira**, **Email**
(SMTP/IMAP), **HTTP**, and the **control-flow** steps — including how to integrate with
**Confluence** through the generic HTTP connector.

A workflow is a JSON document: one **trigger** plus an ordered list of **steps**.
Steps pass data to each other through `{{…}}` expressions. Connector steps that talk to
external systems authenticate through named, reusable **connections**. Every execution
is recorded as a **run** with per-step inputs and outputs you can inspect in the UI.

---

## 1. The design method

Design a workflow in this order — each decision constrains the next:

1. **Pick the trigger.** What starts the workflow: a person, a schedule, or an external
   event?
2. **Identify the systems involved** and create a connection for each (once — they are
   reused across workflows).
3. **Sketch the data flow.** For every step, ask: *what does it need as input, and which
   earlier step (or the trigger) produces that value?* If a value has no producer, you
   are missing a step.
4. **Add control flow last.** Wrap steps in `control.if` where behaviour depends on
   data; wrap them in `control.foreach` where a step must repeat per array element.
5. **Dry-run and inspect.** Trigger the workflow manually, open the run drill-down, and
   check each step's recorded input/output before enabling a cron or webhook trigger.

### Anatomy of a definition

```json
{
  "name": "my-workflow",
  "trigger": { "type": "manual" },
  "steps": [
    { "id": "step-1", "type": "jira.searchIssues", "connection": "my-jira",
      "inputs": { "jql": "project = OPS AND status = Open", "maxResults": 20 } },
    { "id": "step-2", "type": "email.send", "connection": "team-mail",
      "inputs": { "to": "ops@agis.com",
                  "subject": "{{steps.step-1.issues[0].key}} and others need attention" } }
  ]
}
```

| Field | Rules (enforced on save) |
|---|---|
| `name` | Required, non-blank. |
| `trigger.type` | One of `manual`, `cron`, `webhook`. `cron` also requires a valid `expression`. |
| `steps` | At least one step. |
| `steps[].id` | Required and **unique across the whole workflow**, including steps nested in `then` / `else` / `foreach`. |
| `steps[].type` | Must be a known connector type (see §4). |
| `steps[].connection` | Required for Jira/Email steps; must name an existing connection **of the matching type** (a JIRA step cannot use an SMTP connection). |

The definition is validated when you `POST /api/workflows` — errors come back as field
paths (e.g. `steps[1].connection`), so nothing invalid can be saved.

---

## 2. Triggers — how a workflow starts

| Type | Definition | How it fires | Data available |
|---|---|---|---|
| `manual` | `{ "type": "manual" }` | `POST /api/workflows/{id}/run` or the UI Run button | The request body becomes `{{trigger.…}}` |
| `cron` | `{ "type": "cron", "expression": "0 */15 * * * *" }` | On schedule (Spring 6-field cron: second minute hour day month weekday) | None |
| `webhook` | `{ "type": "webhook" }` | `POST /api/hooks/{workflowId}/{token}` — the token URL is generated on save and shown in the UI | The POSTed JSON payload becomes `{{trigger.…}}` |

**Choosing:** use `manual` while designing and for on-demand tasks; `cron` for polling
patterns ("check the inbox every 5 minutes", "send a daily digest"); `webhook` when the
external system can push events to you (preferred over polling when available).

Common cron expressions:

| Expression | Meaning |
|---|---|
| `0 */5 * * * *` | Every 5 minutes |
| `0 0 9 * * MON-FRI` | 09:00 on weekdays |
| `0 0 8 * * MON` | Mondays at 08:00 |

---

## 3. Connections — credentials, created once

Create connections via the UI or `POST /api/connections` before saving a workflow that
references them. Steps refer to a connection **by name**; secrets are redacted in every
API response.

| Type | Config fields | Used by |
|---|---|---|
| `JIRA` | `siteUrl`, `email`, `apiToken` (Atlassian API token) | `jira.createIssue`, `jira.searchIssues`, `jira.addComment` |
| `SMTP` | `host`, `port`, `username?`, `password?`, `tls?`, `from?` | `email.send` |
| `IMAP` | `host`, `port`, `username`, `password`, `ssl?` | `email.readInbox` |
| `HTTP` | optional `baseUrl`, `headers` (e.g. an `Authorization` header) | `http.request` — this is how you reach Confluence, see §6 |

Example:

```json
POST /api/connections
{ "name": "my-jira", "type": "JIRA",
  "config": { "siteUrl": "https://acme.atlassian.net",
              "email": "bot@acme.com", "apiToken": "…" } }
```

> Local development: `docker compose up -d` starts Mailpit, which catches all outgoing
> mail at http://localhost:8025. Mailpit has **no IMAP server**, so point
> `email.readInbox` at a real IMAP account.

---

## 4. Connector reference

The live catalog is always available at `GET /api/connectors`.

### Jira

**`jira.createIssue`** — create an issue; returns the created issue (including `key`).

```json
{ "id": "ticket", "type": "jira.createIssue", "connection": "my-jira",
  "inputs": { "project": "OPS", "issueType": "Task",
              "summary": "Error: {{item.message}}",
              "description": "Reported at {{item.timestamp}}" } }
```

**`jira.searchIssues`** — run a JQL query; returns `{issues: [...]}`.

```json
{ "id": "stale", "type": "jira.searchIssues", "connection": "my-jira",
  "inputs": { "jql": "project = OPS AND status = Open AND updated < -7d",
              "maxResults": 50 } }
```

**`jira.addComment`** — comment on an existing issue.

```json
{ "id": "nudge", "type": "jira.addComment", "connection": "my-jira",
  "inputs": { "issueKey": "{{item.key}}",
              "body": "This ticket has been open for over a week." } }
```

### Email

**`email.send`** — send over SMTP. `html: true` renders `body` as HTML.

```json
{ "id": "notify", "type": "email.send", "connection": "team-mail",
  "inputs": { "to": "ops@agis.com", "cc": "lead@agis.com",
              "subject": "{{steps.stale.issues[0].key}}: weekly stale-ticket report",
              "body": "<h2>Stale tickets</h2>…", "html": true } }
```

**`email.readInbox`** — read an IMAP folder; returns an **array** of
`{from, subject, body, date}` — usually consumed by a `control.foreach`.

```json
{ "id": "inbox", "type": "email.readInbox", "connection": "support-imap",
  "inputs": { "folder": "INBOX", "limit": 10, "unreadOnly": true } }
```

### HTTP (generic — also your Confluence connector, §6)

**`http.request`** — returns `{status, headers, body}`. **A non-2xx response is not an
error**: the step succeeds and you branch on `{{steps.<id>.status}}`. This lets you
handle 404s, rate limits, etc. as ordinary data.

```json
{ "id": "fetch", "type": "http.request",
  "inputs": { "method": "GET", "url": "https://api.example.com/errors",
              "headers": { "Accept": "application/json" } } }
```

With an `HTTP` connection, `url` may be relative to the connection's `baseUrl`, and the
connection's headers (e.g. `Authorization`) are applied automatically — keep tokens in
the connection, not in the workflow definition.

### Control flow

**`control.if`** — evaluate `condition`; run `then` or `else` (both are step lists,
`else` optional).

**`control.foreach`** — resolve `items` to an array; run child `steps` once per
element with `{{item}}` and `{{index}}` in scope.

```json
{ "id": "each-mail", "type": "control.foreach",
  "items": "{{steps.inbox}}",
  "steps": [
    { "id": "triage", "type": "control.if",
      "condition": "{{item.subject}} contains 'URGENT'",
      "then": [
        { "id": "escalate", "type": "jira.createIssue", "connection": "my-jira",
          "inputs": { "project": "SUP", "issueType": "Bug",
                      "summary": "{{item.subject}}",
                      "description": "From {{item.from}}:\n{{item.body}}" } } ],
      "else": [] } ] }
```

Nesting is unrestricted (`if` inside `foreach` inside `if`, …), but every step id must
still be globally unique.

---

## 5. Expressions — wiring data between steps

Anywhere in `inputs`, `condition`, or `items`, `{{…}}` interpolates data from the run:

| Expression | Meaning |
|---|---|
| `{{trigger.customer.email}}` | Field from the webhook payload / manual-run body |
| `{{steps.fetch.body.count}}` | Any field of an **earlier** step's output |
| `{{steps.stale.issues[0].key}}` | Array indexing |
| `{{item.subject}}` / `{{index}}` | Current element / position inside a `foreach` |

Conditions combine comparisons with `&&` / `||`:

```
{{steps.fetch.status}} == 200 && {{steps.fetch.body.count}} > 0
{{item.subject}} contains 'URGENT' || {{item.from}} contains 'vip.com'
```

Supported operators: `==`, `!=`, `>`, `<`, `>=`, `<=`, `contains`.

Rules of thumb:

- You can only reference steps that have **already executed** — order matters, and a
  step inside `then` cannot be referenced from the `else` branch (it never ran).
- To find the exact shape of a step's output, run the workflow once and open the run
  drill-down: every step's resolved input and raw output is stored.
- `foreach` exposes only `{{item}}`/`{{index}}` from its own loop; outer `steps.*` and
  `trigger.*` remain accessible inside the loop body.

---

## 6. Confluence — via the HTTP connector

There is **no dedicated Confluence step type today**. Use `http.request` against the
Confluence Cloud REST API with an `HTTP` connection carrying the auth header.

**Connection** (token = Basic base64 of `email:api-token`, same Atlassian token as Jira):

```json
POST /api/connections
{ "name": "my-confluence", "type": "HTTP",
  "config": { "baseUrl": "https://acme.atlassian.net/wiki/rest/api",
              "headers": { "Authorization": "Basic <base64(email:apiToken)>",
                           "Content-Type": "application/json" } } }
```

**Create a page:**

```json
{ "id": "page", "type": "http.request", "connection": "my-confluence",
  "inputs": { "method": "POST", "url": "/content",
    "body": { "type": "page", "title": "Incident report {{trigger.incidentId}}",
              "space": { "key": "OPS" },
              "body": { "storage": {
                "value": "<p>Summary: {{trigger.summary}}</p>",
                "representation": "storage" } } } } }
```

**Search pages (CQL):**

```json
{ "id": "find", "type": "http.request", "connection": "my-confluence",
  "inputs": { "method": "GET",
              "url": "/content/search?cql=space=OPS and title ~ 'Runbook'" } }
```

Then branch on the result like any HTTP step:
`{{steps.page.status}} == 200`, page URL at `{{steps.page.body._links.self}}`, search
hits at `{{steps.find.body.results[0].title}}`.

---

## 7. Design patterns (recipes)

### Pattern A — Inbox triage: Email → Jira

Poll a support mailbox; open a ticket per unread mail; confirm by email.
*Trigger: cron · Connectors: IMAP, JIRA, SMTP*

```json
{ "name": "support-inbox-triage",
  "trigger": { "type": "cron", "expression": "0 */5 * * * *" },
  "steps": [
    { "id": "inbox", "type": "email.readInbox", "connection": "support-imap",
      "inputs": { "folder": "INBOX", "limit": 20, "unreadOnly": true } },
    { "id": "each", "type": "control.foreach", "items": "{{steps.inbox}}",
      "steps": [
        { "id": "ticket", "type": "jira.createIssue", "connection": "my-jira",
          "inputs": { "project": "SUP", "issueType": "Task",
                      "summary": "{{item.subject}}",
                      "description": "From: {{item.from}}\n\n{{item.body}}" } },
        { "id": "ack", "type": "email.send", "connection": "team-mail",
          "inputs": { "to": "{{item.from}}",
                      "subject": "Re: {{item.subject}}",
                      "body": "We opened {{steps.ticket.key}} for your request." } } ] } ] }
```

### Pattern B — Scheduled digest: Jira → Email

Every Monday, mail the team a list of stale tickets — only if there are any.
*Trigger: cron · Connectors: JIRA, SMTP*

Steps: `jira.searchIssues` (JQL `updated < -7d AND status = Open`) →
`control.if` on `{{steps.search.issues[0].key}} != ''` → inside `then`, a
`control.foreach` that builds per-ticket `jira.addComment` nudges, then one
`email.send` summary.

### Pattern C — Webhook escalation: alert → Jira + Confluence + Email

An external monitor POSTs an alert; create a ticket, publish an incident page, notify.
*Trigger: webhook · Connectors: JIRA, HTTP (Confluence), SMTP*

```json
{ "name": "incident-escalation",
  "trigger": { "type": "webhook" },
  "steps": [
    { "id": "severity", "type": "control.if",
      "condition": "{{trigger.severity}} == 'critical'",
      "then": [
        { "id": "ticket", "type": "jira.createIssue", "connection": "my-jira",
          "inputs": { "project": "OPS", "issueType": "Bug",
                      "summary": "[CRITICAL] {{trigger.title}}",
                      "description": "{{trigger.details}}" } },
        { "id": "page", "type": "http.request", "connection": "my-confluence",
          "inputs": { "method": "POST", "url": "/content",
            "body": { "type": "page",
                      "title": "Incident {{steps.ticket.key}}",
                      "space": { "key": "OPS" },
                      "body": { "storage": {
                        "value": "<p>{{trigger.details}}</p>",
                        "representation": "storage" } } } } },
        { "id": "notify", "type": "email.send", "connection": "team-mail",
          "inputs": { "to": "oncall@agis.com",
                      "subject": "CRITICAL: {{trigger.title}} → {{steps.ticket.key}}",
                      "body": "Ticket {{steps.ticket.key}} created; incident page published." } } ],
      "else": [
        { "id": "log-ticket", "type": "jira.createIssue", "connection": "my-jira",
          "inputs": { "project": "OPS", "issueType": "Task",
                      "summary": "{{trigger.title}}",
                      "description": "{{trigger.details}}" } } ] } ] }
```

### Pattern D — API polling with status branching

`http.request` (GET an external API) → `control.if` on
`{{steps.fetch.status}} == 200 && {{steps.fetch.body.count}} > 0` → `foreach` over
`{{steps.fetch.body.errors}}` creating Jira issues. The `else` branch can `email.send`
an "API unreachable" alert when `status` is not 200 — remember non-2xx responses are
data, not failures.

---

## 8. Error handling & runtime behaviour

- **Fail-fast:** if any step throws (bad expression, unreachable SMTP host, Jira auth
  failure, `foreach` `items` not resolving to an array), that step is recorded as
  `FAILED` with the error message and **the whole run stops** — later steps do not run.
  There is no retry or `try/catch` step today.
- **The one exception:** `http.request` succeeds on any HTTP status. Design external
  API calls so that expected failures (404, 429, 5xx) are handled with `control.if` on
  `status` instead of crashing the run.
- **Observability:** every step run persists its resolved input, output, timing, and
  error. Use `GET /api/runs/{id}` or the UI drill-down to debug; this is also the
  fastest way to learn a connector's exact output shape.
- **Idempotency is on you:** a cron inbox poll with `unreadOnly: true` naturally avoids
  duplicates, but a `jira.searchIssues`-driven workflow will re-match the same issues
  every run unless your JQL excludes already-processed ones (e.g. by label or status).
- **Disabling:** `PATCH /api/workflows/{id}` with `{"enabled": false}` stops cron and
  webhook triggering without deleting the definition.

---

## 9. Design checklist

Before enabling a workflow:

- [ ] Connections exist, are the right type, and were tested with a manual run.
- [ ] Every `{{steps.<id>.…}}` reference points to a step that runs **earlier** and on
      the same branch.
- [ ] Every step id is unique, short, and descriptive (`ticket`, not `step7`).
- [ ] `foreach.items` resolves to an array (check a real run's output).
- [ ] External HTTP calls branch on `status`; you decided what happens on non-200.
- [ ] Cron workflows are idempotent — running twice doesn't duplicate tickets/emails.
- [ ] Secrets live in connections (or connection headers for HTTP), never inline in the
      definition.
- [ ] You ran it manually at least once and inspected the run drill-down.

---

## Appendix — API quick reference

| Endpoint | Purpose |
|---|---|
| `GET /api/connectors` | Live catalog of step types + expected inputs |
| `POST /api/connections` · `GET` · `DELETE /{name}` | Manage credentials |
| `POST /api/workflows` · `PUT /{id}` · `GET [/{id}]` · `DELETE /{id}` | Workflow CRUD (validated on save) |
| `PATCH /api/workflows/{id}` `{"enabled": bool}` | Enable/disable triggering |
| `POST /api/workflows/{id}/run` | Manual trigger → `202 {runId}` |
| `POST /api/hooks/{workflowId}/{token}` | Webhook trigger |
| `GET /api/runs?workflowId=` · `GET /api/runs/{id}` | Run history and step drill-down |
