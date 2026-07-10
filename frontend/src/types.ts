export interface Workflow {
  id: string;
  name: string;
  enabled: boolean;
  trigger: { type: string; expression?: string };
  definition: unknown;
  webhookToken: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface WorkflowRun {
  id: string;
  workflowId: string;
  status: "QUEUED" | "RUNNING" | "SUCCEEDED" | "FAILED";
  triggerPayload: unknown;
  error: string | null;
  startedAt: string | null;
  finishedAt: string | null;
  createdAt: string;
}

export interface StepRun {
  id: string;
  workflowRunId: string;
  stepId: string;
  stepType: string;
  status: "SUCCEEDED" | "FAILED";
  input: unknown;
  output: unknown;
  error: string | null;
  startedAt: string | null;
  finishedAt: string | null;
}

export interface RunDetail {
  run: WorkflowRun;
  steps: StepRun[];
}

export interface Connection {
  id: string;
  name: string;
  type: "SMTP" | "IMAP" | "JIRA" | "HTTP";
  config: Record<string, unknown>;
  createdAt: string;
}

export interface ConnectorInfo {
  type: string;
  description: string;
  connectionType: string | null;
  inputs: string[];
}

export interface FieldError {
  field: string;
  message: string;
}
