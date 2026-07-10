import { useEffect, useState } from "react";
import { useNavigate, useSearchParams } from "react-router-dom";
import { api } from "../api/client";
import type { Workflow, WorkflowRun } from "../types";

export default function RunsPage() {
  const [runs, setRuns] = useState<WorkflowRun[]>([]);
  const [workflows, setWorkflows] = useState<Map<string, Workflow>>(new Map());
  const [error, setError] = useState<string | null>(null);
  const [searchParams] = useSearchParams();
  const navigate = useNavigate();
  const workflowId = searchParams.get("workflowId") ?? undefined;

  useEffect(() => {
    api.listWorkflows()
      .then((list) => setWorkflows(new Map(list.map((wf) => [wf.id, wf]))))
      .catch(() => {});
  }, []);

  useEffect(() => {
    const load = () => api.listRuns(workflowId).then(setRuns).catch((e) => setError(e.message));
    load();
    const timer = setInterval(load, 3000); // live view while runs execute
    return () => clearInterval(timer);
  }, [workflowId]);

  return (
    <>
      <div className="page-header">
        <div>
          <h1>Runs</h1>
          <div className="page-sub">Every execution with its status — click a run for the step-by-step drill-down. Auto-refreshes.</div>
        </div>
      </div>

      {error && <div className="errors">{error}</div>}

      <div className="card">
        {runs.length === 0 ? (
          <div className="empty">No runs yet — trigger a workflow to see it here.</div>
        ) : (
          <table>
            <thead>
              <tr>
                <th>Workflow</th>
                <th>Status</th>
                <th>Queued</th>
                <th>Duration</th>
                <th>Error</th>
              </tr>
            </thead>
            <tbody>
              {runs.map((run) => (
                <tr key={run.id} className="clickable" onClick={() => navigate(`/runs/${run.id}`)}>
                  <td><strong>{workflows.get(run.workflowId)?.name ?? run.workflowId.slice(0, 8)}</strong></td>
                  <td><span className={`badge ${run.status}`}>{run.status}</span></td>
                  <td>{new Date(run.createdAt).toLocaleString()}</td>
                  <td>{duration(run)}</td>
                  <td className="mono" style={{ color: "var(--red)" }}>
                    {run.error ? truncate(run.error, 60) : ""}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>
    </>
  );
}

function duration(run: WorkflowRun): string {
  if (!run.startedAt || !run.finishedAt) return "—";
  const ms = new Date(run.finishedAt).getTime() - new Date(run.startedAt).getTime();
  return ms < 1000 ? `${ms} ms` : `${(ms / 1000).toFixed(1)} s`;
}

function truncate(text: string, max: number): string {
  return text.length > max ? text.slice(0, max) + "…" : text;
}
