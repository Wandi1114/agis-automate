# Agis Automate Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build a Power-Automate-style workflow platform: two Spring Boot microservices (API + execution engine) communicating over Redis, PostgreSQL persistence with Flyway migrations, connectors (HTTP, Email SMTP/IMAP, Jira), and a React frontend.

**Architecture:** `backend/` is a Maven multi-module project: `agis-common` (JPA entities, repositories, workflow definition model, connector catalog, queue contract), `workflow-service` (port 8080 — REST API for workflows/connections/runs, webhook + manual + cron triggers; enqueues run IDs to Redis), and `engine-service` (port 8081 — BRPOP consumer that loads the run, interprets the definition, executes connector steps, persists step results). `frontend/` is a Vite + React + TypeScript SPA proxying `/api` to workflow-service. Docker Compose provides PostgreSQL, Redis, and Mailpit.

**Tech Stack:** Java 21, Spring Boot 3.3, Maven multi-module, PostgreSQL 16, Flyway, Spring Data JPA + Redis, Jakarta Mail (angus), React 18 + Vite + TypeScript, react-router.

## Global Constraints

- Backend root: `backend/` (Maven parent `com.agis:agis-automate-backend`), frontend root: `frontend/`
- Java 21, Spring Boot 3.3.x
- All tables created ONLY by Flyway migrations in `workflow-service` (`spring.flyway.enabled=true` on startup; manual trigger via `mvn -pl workflow-service flyway:migrate` using the flyway-maven-plugin)
- `engine-service` must NOT run migrations (`spring.flyway.enabled=false`) and uses `ddl-auto: validate`... both services use `hibernate.ddl-auto: none` — schema is Flyway's job
- Queue contract: Redis list key `agis:runs:queue`, payload = workflow_run UUID as plain string
- Run statuses: `QUEUED, RUNNING, SUCCEEDED, FAILED`; step statuses: `SUCCEEDED, FAILED`
- Expression syntax: `{{path.to.value}}`; condition operators `==, !=, >, <, >=, <=, contains`, combinable with `&&`/`||`
- Connector types (exact strings): `http.request`, `email.send`, `email.readInbox`, `jira.createIssue`, `jira.searchIssues`, `jira.addComment`, `control.if`, `control.foreach`
- Connection types: `SMTP, IMAP, JIRA, HTTP`
- Docker Compose services: `postgres` (5432, db `agis`, user/pass `agis`/`agis`), `redis` (6379), `mailpit` (SMTP 1025, IMAP-ish POP not needed — Mailpit exposes SMTP 1025 + web UI 8025; IMAP reads in dev point at Mailpit's... Mailpit has no IMAP: dev IMAP tests use a real account or greenmail in tests)
- Secrets in `connection.config` are redacted in every API response (fields named `password`, `apiToken` → `"***"`)

---

### Task 1: Repo layout, Maven scaffold, Docker Compose

**Files:**
- Create: `docker-compose.yml`, `README.md`
- Create: `backend/pom.xml` (parent), `backend/agis-common/pom.xml`, `backend/workflow-service/pom.xml`, `backend/engine-service/pom.xml`
- Create: `backend/workflow-service/src/main/java/com/agis/workflow/WorkflowServiceApplication.java`
- Create: `backend/engine-service/src/main/java/com/agis/engine/EngineServiceApplication.java`
- Create: `backend/workflow-service/src/main/resources/application.yml`, `backend/engine-service/src/main/resources/application.yml`
- Delete: `src/Main.java`, `agis-automate.iml` (IntelliJ scaffold)

**Interfaces:**
- Produces: running skeleton apps; compose stack `postgres:16`, `redis:7`, `axllent/mailpit` with ports per Global Constraints.

- [ ] Parent pom: packaging `pom`, modules common/workflow-service/engine-service, spring-boot 3.3.x BOM, java.version 21
- [ ] workflow-service application.yml: datasource `jdbc:postgresql://localhost:5432/agis`, flyway enabled, redis localhost:6379, `server.port: 8080`, `spring.jpa.hibernate.ddl-auto: none`
- [ ] engine-service application.yml: same datasource/redis, `flyway.enabled: false`, `server.port: 8081`
- [ ] Verify: `docker compose up -d` then `mvn -f backend/pom.xml package` → BUILD SUCCESS
- [ ] Commit: `feat: scaffold multi-module backend and docker compose stack`

### Task 2: Flyway migration V1 (schema)

**Files:**
- Create: `backend/workflow-service/src/main/resources/db/migration/V1__init.sql`
- Modify: `backend/workflow-service/pom.xml` (flyway-maven-plugin with db url/user so `mvn flyway:migrate` works standalone)

**Interfaces:**
- Produces tables: `workflow(id uuid pk, name text unique, enabled bool, trigger jsonb, definition jsonb, webhook_token text, created_at, updated_at)`, `workflow_run(id uuid pk, workflow_id fk, status text, trigger_payload jsonb, error text, started_at, finished_at, created_at)`, `step_run(id uuid pk, workflow_run_id fk, step_id text, step_type text, status text, input jsonb, output jsonb, error text, started_at, finished_at)`, `connection(id uuid pk, name text unique, type text, config jsonb, created_at)`

- [ ] Write V1__init.sql with all four tables + indexes on `workflow_run(workflow_id)`, `step_run(workflow_run_id)`
- [ ] Verify auto-trigger: start workflow-service → Flyway log line `Successfully applied 1 migration`
- [ ] Verify manual trigger: `mvn -f backend/pom.xml -pl workflow-service flyway:migrate` → `Schema "public" is up to date`
- [ ] Commit: `feat: add V1 schema migration`

### Task 3: Common module — entities, repositories, definition model, queue contract

**Files:**
- Create in `backend/agis-common/src/main/java/com/agis/common/`:
  - `entity/WorkflowEntity.java`, `entity/WorkflowRunEntity.java`, `entity/StepRunEntity.java`, `entity/ConnectionEntity.java` (JSONB columns via `@JdbcTypeCode(SqlTypes.JSON)` mapped to Jackson `JsonNode`)
  - `repo/WorkflowRepository.java`, `repo/WorkflowRunRepository.java`, `repo/StepRunRepository.java`, `repo/ConnectionRepository.java` (Spring Data JPA)
  - `model/WorkflowDefinition.java`, `model/StepDefinition.java`, `model/TriggerDefinition.java` (Jackson-deserializable from `workflow.definition`)
  - `queue/RunQueue.java` — constant `QUEUE_KEY = "agis:runs:queue"` + `enqueue(StringRedisTemplate, UUID)` helper
  - `catalog/ConnectorCatalog.java` — static list of connector types with human description + expected input field names (drives validation + `GET /api/connectors`)
- Test: `backend/agis-common/src/test/java/com/agis/common/model/WorkflowDefinitionTest.java` (deserialize the spec's example JSON; assert nested if/foreach parse)

**Interfaces:**
- Produces: `StepDefinition { String id; String type; JsonNode inputs; String connection; String condition; List<StepDefinition> then; List<StepDefinition> elseSteps(@JsonProperty("else")); String items; List<StepDefinition> steps; }`
- `TriggerDefinition { String type; /* manual|cron|webhook */ String expression; }`

- [ ] Write failing WorkflowDefinitionTest → run → fails (class missing)
- [ ] Implement model, entities, repos, catalog, queue helper → test passes
- [ ] Commit: `feat: shared domain model, entities, connector catalog, run queue contract`

### Task 4: Connections API (workflow-service)

**Files:**
- Create: `backend/workflow-service/src/main/java/com/agis/workflow/connection/ConnectionController.java`, `ConnectionService.java`
- Test: `ConnectionServiceTest.java` (redaction of `password`/`apiToken`)

**Interfaces:**
- `POST /api/connections {name,type,config}` → 201; `GET /api/connections` (secrets `***`); `DELETE /api/connections/{name}` → 204, 409 if referenced by a workflow

- [ ] TDD redaction logic; wire controller; commit `feat: connections API with secret redaction`

### Task 5: Workflow CRUD + validation (workflow-service)

**Files:**
- Create: `workflow/WorkflowController.java`, `workflow/WorkflowService.java`, `workflow/WorkflowValidator.java`, shared error handler `api/ApiExceptionHandler.java`
- Test: `WorkflowValidatorTest.java`

**Interfaces:**
- Validation rules: step ids unique (recursive), `type` in ConnectorCatalog, referenced connections exist, cron parses (`CronExpression.parse`), webhook trigger generates `webhook_token` (UUID) on save
- `POST/PUT/GET/DELETE /api/workflows[/{id}]`; validation failure → 400 `{errors:[{field,message}]}`

- [ ] TDD validator (dup ids, unknown type, missing connection, bad cron); wire CRUD; commit `feat: workflow CRUD with definition validation`

### Task 6: Triggers — manual, webhook, cron (workflow-service)

**Files:**
- Create: `trigger/RunTriggerService.java` (creates QUEUED workflow_run + `RunQueue.enqueue`), `trigger/RunController.java` (`POST /api/workflows/{id}/run` → 202 `{runId}`), `trigger/WebhookController.java` (`POST /api/hooks/{workflowId}/{token}`, 404 on bad token), `trigger/CronRegistrar.java` (registers enabled cron workflows with `ThreadPoolTaskScheduler` at startup + re-registers on workflow change events)
- Test: `RunTriggerServiceTest.java`, `CronRegistrarTest.java`

**Interfaces:**
- Consumes: `RunQueue.QUEUE_KEY`; Produces: QUEUED rows consumed by engine-service (Task 8)

- [ ] TDD trigger service + registrar; commit `feat: manual, webhook and cron triggers enqueue runs`

### Task 7: Engine core — ExpressionResolver + RunContext (engine-service)

**Files:**
- Create: `backend/engine-service/src/main/java/com/agis/engine/core/RunContext.java`, `core/ExpressionResolver.java`
- Test: `ExpressionResolverTest.java` (path navigation incl. array index, whole-node substitution when template is exactly one `{{...}}`, string interpolation otherwise, all comparison ops, `&&`/`||`, `contains`, missing-path error)

**Interfaces:**
- `RunContext { void putStepOutput(String id, JsonNode out); RunContext childScope(JsonNode item, int index); JsonNode lookup(String path); }`
- `ExpressionResolver { JsonNode resolve(JsonNode template, RunContext ctx); String resolveString(String s, RunContext ctx); boolean evalCondition(String cond, RunContext ctx); }`

- [ ] TDD the resolver exhaustively (this is the engine's riskiest logic); commit `feat: expression resolver and run context`

### Task 8: Engine — StepExecutor, WorkflowRunner, Redis consumer (engine-service)

**Files:**
- Create: `core/StepExecutor.java`, `core/WorkflowRunner.java`, `core/RunQueueListener.java` (dedicated thread loop `BRPOP agis:runs:queue 5s`), `connector/Connector.java`, `connector/ConnectorRegistry.java`, `connector/ConnectorException.java`
- Test: `WorkflowRunnerTest.java` with fake connectors (sequential data passing, if/else both branches, foreach with `item`, failure marks run FAILED and stops)

**Interfaces:**
- `Connector { String type(); JsonNode execute(JsonNode inputs, ConnectionEntity connection) throws ConnectorException; }`
- Runner: loads run+workflow, sets RUNNING, executes steps, persists step_run rows with resolved input/output snapshots, finalizes SUCCEEDED/FAILED in `finally`

- [ ] TDD runner semantics with fakes; wire listener; commit `feat: workflow runner, step executor and redis run consumer`

### Task 9: Connectors — HTTP, Email, Jira (engine-service)

**Files:**
- Create: `connector/http/HttpRequestConnector.java` (Spring `RestClient`; returns `{status, headers, body}`, body JSON-parsed when possible; never throws on non-2xx — status is data)
- Create: `connector/email/EmailSendConnector.java` (SMTP via jakarta mail, config from SMTP connection), `connector/email/EmailReadInboxConnector.java` (IMAP; inputs `{folder="INBOX", limit=10, unreadOnly=true}` → array of `{from,subject,body,date}`)
- Create: `connector/jira/JiraConnectors.java` → three `Connector` beans: createIssue (`POST /rest/api/3/issue`), searchIssues (`POST /rest/api/3/search/jql`), addComment (`POST /rest/api/3/issue/{key}/comment`); Basic auth email:apiToken from JIRA connection
- Test: `HttpRequestConnectorTest.java` + `JiraConnectorsTest.java` against WireMock; `EmailSendConnectorTest.java` against GreenMail

- [ ] TDD each connector; commit `feat: http, email and jira connectors`

### Task 10: Runs API + connector catalog endpoint (workflow-service)

**Files:**
- Create: `run/RunQueryController.java` (`GET /api/runs?workflowId=`, `GET /api/runs/{id}` with nested step runs), `connectorinfo/ConnectorInfoController.java` (`GET /api/connectors` from ConnectorCatalog)

- [ ] Wire + verify via curl; commit `feat: run history API and connector catalog endpoint`

### Task 11: Frontend (Vite + React + TS)

**Files:**
- Create `frontend/` via Vite react-ts template; `vite.config.ts` proxies `/api` → `http://localhost:8080`
- Create: `src/api/client.ts` (typed fetch helpers), `src/pages/WorkflowsPage.tsx` (list, enable/disable, run-now button), `src/pages/WorkflowEditorPage.tsx` (name/trigger form + JSON definition editor with save-time validation errors surfaced), `src/pages/RunsPage.tsx` (run list w/ status badges, auto-refresh), `src/pages/RunDetailPage.tsx` (step drill-down: input/output JSON per step), `src/pages/ConnectionsPage.tsx` (create/list/delete), `src/App.tsx` (router + sidebar layout), `src/index.css` (design system: dark sidebar, light content, status colors)

- [ ] `npm run build` passes; manual smoke against running backend; commit `feat: react frontend for workflows, runs and connections`

### Task 12: End-to-end verification + README

- [ ] `docker compose up -d`; start both services; create SMTP connection (Mailpit) + demo workflow (http.request → control.if → email.send) via curl; trigger; assert `GET /api/runs/{id}` shows SUCCEEDED steps and Mailpit UI (http://localhost:8025) received the mail
- [ ] README: architecture diagram, quickstart, migration trigger instructions (auto + `mvn -pl workflow-service flyway:migrate`), API reference table
- [ ] Commit: `docs: README with quickstart and architecture`

## Self-Review Notes

- Spec coverage: all v1 requirements mapped (triggers T6, control flow T7/T8, connectors T9, connections T4, run history T10, migrations T2, compose T1, frontend T11). Retries/auth deferred per spec.
- Mailpit has no IMAP server — `email.readInbox` is dev-tested with GreenMail in unit tests and real IMAP accounts in production use. Noted in README.
- Type consistency: `Connector`/`StepDefinition`/queue key are defined once in Tasks 3/8 and referenced verbatim elsewhere.
