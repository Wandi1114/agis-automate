import { useEffect, useState } from "react";
import { Link, useParams } from "react-router-dom";
import { api } from "../api/client";
import type { RunDetail, StepRun } from "../types";

export default function RunDetailPage() {
  const { id } = useParams();
  const [detail, setDetail] = useState<RunDetail | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [open, setOpen] = useState<Set<string>>(new Set());

  useEffect(() => {
    if (!id) return;
    const load = () => api.getRun(id).then(setDetail).catch((e) => setError(e.message));
    load();
    const timer = setInterval(load, 2000);
    return () => clearInterval(timer);
  }, [id]);

  if (error) return <div className="errors">{error}</div>;
  if (!detail) return <div className="empty">Loading…</div>;

  const { run, steps } = detail;
  const live = run.status === "QUEUED" || run.status === "RUNNING";

  function toggle(stepRunId: string) {
    setOpen((prev) => {
      const next = new Set(prev);
      if (next.has(stepRunId)) {
        next.delete(stepRunId);
      } else {
        next.add(stepRunId);
      }
      return next;
    });
  }

  return (
    <>
      <div className="page-header">
        <div>
          <h1>
            Run <span className="mono">{run.id.slice(0, 8)}</span>{" "}
            <span className={`badge ${run.status}`}>{run.status}</span>
            {live && <span className="page-sub"> refreshing…</span>}
          </h1>
          <div className="page-sub">
            <Link to="/runs">← All runs</Link>
          </div>
        </div>
      </div>

      <div className="card" style={{ marginBottom: 18 }}>
        <div className="run-meta">
          <div>
            <span className="k">Queued</span>
            <span>{new Date(run.createdAt).toLocaleString()}</span>
          </div>
          <div>
            <span className="k">Started</span>
            <span>{run.startedAt ? new Date(run.startedAt).toLocaleString() : "—"}</span>
          </div>
          <div>
            <span className="k">Finished</span>
            <span>{run.finishedAt ? new Date(run.finishedAt).toLocaleString() : "—"}</span>
          </div>
          {run.triggerPayload != null && (
            <div>
              <span className="k">Trigger payload</span>
              <span className="mono">{JSON.stringify(run.triggerPayload)}</span>
            </div>
          )}
        </div>
        {run.error && <div className="step-error" style={{ margin: "0 20px 16px" }}>{run.error}</div>}
      </div>

      <h2 style={{ fontSize: 16 }}>Steps</h2>
      {steps.length === 0 && <div className="card empty">No steps executed{live ? " yet" : ""}.</div>}
      {steps.map((step) => (
        <StepCard key={step.id} step={step} open={open.has(step.id)} onToggle={() => toggle(step.id)} />
      ))}
    </>
  );
}

function StepCard({ step, open, onToggle }: { step: StepRun; open: boolean; onToggle: () => void }) {
  return (
    <div className="step-card">
      <div className="step-head" onClick={onToggle}>
        <span className={`badge ${step.status}`}>{step.status === "SUCCEEDED" ? "✓" : "✗"}</span>
        <span className="step-id">{step.stepId}</span>
        <span className="badge type">{step.stepType}</span>
        <span style={{ marginLeft: "auto", color: "var(--text-muted)", fontSize: 12 }}>
          {open ? "▾" : "▸"}
        </span>
      </div>
      {open && (
        <div className="step-body">
          <div>
            <h4>Input</h4>
            <pre className="json">{JSON.stringify(step.input, null, 2) ?? "null"}</pre>
          </div>
          <div>
            <h4>Output</h4>
            <pre className="json">{JSON.stringify(step.output, null, 2) ?? "null"}</pre>
          </div>
          {step.error && <div className="step-error">{step.error}</div>}
        </div>
      )}
    </div>
  );
}
