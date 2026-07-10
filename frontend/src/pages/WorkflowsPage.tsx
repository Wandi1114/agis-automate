import { useCallback, useEffect, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { api } from "../api/client";
import type { Workflow } from "../types";

export default function WorkflowsPage() {
  const [workflows, setWorkflows] = useState<Workflow[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [busyId, setBusyId] = useState<string | null>(null);
  const navigate = useNavigate();

  const reload = useCallback(() => {
    api.listWorkflows().then(setWorkflows).catch((e) => setError(e.message));
  }, []);

  useEffect(reload, [reload]);

  async function runNow(wf: Workflow) {
    setBusyId(wf.id);
    setError(null);
    try {
      const { runId } = await api.runWorkflow(wf.id);
      navigate(`/runs/${runId}`);
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusyId(null);
    }
  }

  async function toggle(wf: Workflow) {
    try {
      await api.setWorkflowEnabled(wf.id, !wf.enabled);
      reload();
    } catch (e) {
      setError((e as Error).message);
    }
  }

  async function remove(wf: Workflow) {
    if (!window.confirm(`Delete workflow "${wf.name}"? Its run history is deleted too.`)) return;
    try {
      await api.deleteWorkflow(wf.id);
      reload();
    } catch (e) {
      setError((e as Error).message);
    }
  }

  return (
    <>
      <div className="page-header">
        <div>
          <h1>Workflows</h1>
          <div className="page-sub">Define flows of connector steps, then trigger them manually, on a schedule or via webhook.</div>
        </div>
        <Link to="/workflows/new">
          <button className="primary">+ New workflow</button>
        </Link>
      </div>

      {error && <div className="errors">{error}</div>}

      <div className="card">
        {workflows.length === 0 ? (
          <div className="empty">No workflows yet — create your first one.</div>
        ) : (
          <table>
            <thead>
              <tr>
                <th>Name</th>
                <th>Trigger</th>
                <th>Status</th>
                <th style={{ textAlign: "right" }}>Actions</th>
              </tr>
            </thead>
            <tbody>
              {workflows.map((wf) => (
                <tr key={wf.id}>
                  <td>
                    <strong>{wf.name}</strong>
                    {wf.trigger?.type === "webhook" && wf.webhookToken && (
                      <div className="hint mono">POST /api/hooks/{wf.id}/{wf.webhookToken}</div>
                    )}
                  </td>
                  <td>
                    <span className="badge type">
                      {wf.trigger?.type}
                      {wf.trigger?.expression ? ` · ${wf.trigger.expression}` : ""}
                    </span>
                  </td>
                  <td>
                    <span className={`badge ${wf.enabled ? "SUCCEEDED" : "off"}`}>
                      {wf.enabled ? "enabled" : "disabled"}
                    </span>
                  </td>
                  <td>
                    <div className="row-actions">
                      <button disabled={busyId === wf.id || !wf.enabled} onClick={() => runNow(wf)}>
                        {busyId === wf.id ? "Starting…" : "▶ Run"}
                      </button>
                      <button onClick={() => toggle(wf)}>{wf.enabled ? "Disable" : "Enable"}</button>
                      <button onClick={() => navigate(`/workflows/${wf.id}/edit`)}>Edit</button>
                      <button className="danger" onClick={() => remove(wf)}>Delete</button>
                    </div>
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
