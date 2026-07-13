import type {
  Connection,
  ConnectorInfo,
  FieldError,
  RunDetail,
  TestResult,
  Workflow,
  WorkflowRun,
} from "../types";

export class ApiError extends Error {
  fieldErrors: FieldError[];

  constructor(message: string, fieldErrors: FieldError[] = []) {
    super(message);
    this.fieldErrors = fieldErrors;
  }
}

async function request<T>(url: string, init?: RequestInit): Promise<T> {
  const res = await fetch(url, {
    headers: init?.body ? { "Content-Type": "application/json" } : undefined,
    ...init,
  });
  if (res.status === 204) {
    return undefined as T;
  }
  const body = await res.json().catch(() => null);
  if (!res.ok) {
    if (body?.errors) {
      throw new ApiError("Validation failed", body.errors);
    }
    throw new ApiError(body?.error ?? `Request failed (${res.status})`);
  }
  return body as T;
}

export const api = {
  listWorkflows: () => request<Workflow[]>("/api/workflows"),
  getWorkflow: (id: string) => request<Workflow>(`/api/workflows/${id}`),
  createWorkflow: (definition: unknown) =>
    request<Workflow>("/api/workflows", { method: "POST", body: JSON.stringify(definition) }),
  updateWorkflow: (id: string, definition: unknown) =>
    request<Workflow>(`/api/workflows/${id}`, { method: "PUT", body: JSON.stringify(definition) }),
  setWorkflowEnabled: (id: string, enabled: boolean) =>
    request<Workflow>(`/api/workflows/${id}`, { method: "PATCH", body: JSON.stringify({ enabled }) }),
  deleteWorkflow: (id: string) =>
    request<void>(`/api/workflows/${id}`, { method: "DELETE" }),
  runWorkflow: (id: string, payload?: unknown) =>
    request<{ runId: string }>(`/api/workflows/${id}/run`, {
      method: "POST",
      body: JSON.stringify(payload ?? {}),
    }),

  listRuns: (workflowId?: string) =>
    request<WorkflowRun[]>(workflowId ? `/api/runs?workflowId=${workflowId}` : "/api/runs"),
  getRun: (id: string) => request<RunDetail>(`/api/runs/${id}`),

  listConnections: () => request<Connection[]>("/api/connections"),
  testConnection: (type: string, config: unknown) =>
    request<TestResult>("/api/connections/test", {
      method: "POST",
      body: JSON.stringify({ type, config }),
    }),
  testSavedConnection: (name: string) =>
    request<TestResult>(`/api/connections/${name}/test`, { method: "POST", body: "{}" }),
  createConnection: (name: string, type: string, config: unknown) =>
    request<Connection>("/api/connections", {
      method: "POST",
      body: JSON.stringify({ name, type, config }),
    }),
  deleteConnection: (name: string) =>
    request<void>(`/api/connections/${name}`, { method: "DELETE" }),

  listConnectors: () => request<ConnectorInfo[]>("/api/connectors"),
};
