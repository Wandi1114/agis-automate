-- Agis Automate initial schema

CREATE TABLE workflow (
    id            UUID PRIMARY KEY,
    name          TEXT NOT NULL UNIQUE,
    enabled       BOOLEAN NOT NULL DEFAULT TRUE,
    trigger       JSONB NOT NULL,
    definition    JSONB NOT NULL,
    webhook_token TEXT,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE workflow_run (
    id              UUID PRIMARY KEY,
    workflow_id     UUID NOT NULL REFERENCES workflow (id) ON DELETE CASCADE,
    status          TEXT NOT NULL, -- QUEUED | RUNNING | SUCCEEDED | FAILED
    trigger_payload JSONB,
    error           TEXT,
    started_at      TIMESTAMPTZ,
    finished_at     TIMESTAMPTZ,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_workflow_run_workflow ON workflow_run (workflow_id);
CREATE INDEX idx_workflow_run_status ON workflow_run (status);

CREATE TABLE step_run (
    id              UUID PRIMARY KEY,
    workflow_run_id UUID NOT NULL REFERENCES workflow_run (id) ON DELETE CASCADE,
    step_id         TEXT NOT NULL,
    step_type       TEXT NOT NULL,
    status          TEXT NOT NULL, -- SUCCEEDED | FAILED
    input           JSONB,
    output          JSONB,
    error           TEXT,
    started_at      TIMESTAMPTZ,
    finished_at     TIMESTAMPTZ
);

CREATE INDEX idx_step_run_workflow_run ON step_run (workflow_run_id);

CREATE TABLE connection (
    id         UUID PRIMARY KEY,
    name       TEXT NOT NULL UNIQUE,
    type       TEXT NOT NULL, -- SMTP | IMAP | JIRA | HTTP
    config     JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
