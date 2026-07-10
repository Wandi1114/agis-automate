import { useEffect, useState } from "react";
import { useNavigate, useParams } from "react-router-dom";
import { ApiError, api } from "../api/client";
import type { ConnectorInfo, FieldError } from "../types";

const TEMPLATE = `{
  "name": "my-workflow",
  "trigger": { "type": "manual" },
  "steps": [
    {
      "id": "fetch",
      "type": "http.request",
      "inputs": { "method": "GET", "url": "https://api.github.com/zen" }
    },
    {
      "id": "check",
      "type": "control.if",
      "condition": "{{steps.fetch.status}} == 200",
      "then": [
        {
          "id": "notify",
          "type": "email.send",
          "connection": "local-mail",
          "inputs": {
            "to": "ops@agis.local",
            "subject": "Zen of the day",
            "body": "GitHub says: {{steps.fetch.body}}"
          }
        }
      ],
      "else": []
    }
  ]
}`;

export default function WorkflowEditorPage() {
  const { id } = useParams();
  const navigate = useNavigate();
  const [text, setText] = useState(TEMPLATE);
  const [errors, setErrors] = useState<FieldError[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [connectors, setConnectors] = useState<ConnectorInfo[]>([]);
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    api.listConnectors().then(setConnectors).catch(() => {});
    if (id) {
      api
        .getWorkflow(id)
        .then((wf) => setText(JSON.stringify(wf.definition, null, 2)))
        .catch((e) => setError(e.message));
    }
  }, [id]);

  async function save() {
    setErrors([]);
    setError(null);

    let definition: unknown;
    try {
      definition = JSON.parse(text);
    } catch (e) {
      setError(`Not valid JSON: ${(e as Error).message}`);
      return;
    }

    setSaving(true);
    try {
      if (id) {
        await api.updateWorkflow(id, definition);
      } else {
        await api.createWorkflow(definition);
      }
      navigate("/workflows");
    } catch (e) {
      if (e instanceof ApiError && e.fieldErrors.length > 0) {
        setErrors(e.fieldErrors);
      } else {
        setError((e as Error).message);
      }
    } finally {
      setSaving(false);
    }
  }

  return (
    <>
      <div className="page-header">
        <div>
          <h1>{id ? "Edit workflow" : "New workflow"}</h1>
          <div className="page-sub">
            The definition is a JSON document: a trigger plus a list of steps. Reference earlier
            outputs with <code className="mono">{"{{steps.<id>.…}}"}</code>, webhook/trigger data with{" "}
            <code className="mono">{"{{trigger.…}}"}</code>, and loop values with{" "}
            <code className="mono">{"{{item}}"}</code> / <code className="mono">{"{{index}}"}</code>.
          </div>
        </div>
      </div>

      {error && <div className="errors">{error}</div>}
      {errors.length > 0 && (
        <div className="errors">
          Validation failed:
          <ul>
            {errors.map((e, i) => (
              <li key={i}>
                <span className="mono">{e.field}</span> — {e.message}
              </li>
            ))}
          </ul>
        </div>
      )}

      <div className="form-card">
        <label htmlFor="definition">Definition (JSON)</label>
        <textarea
          id="definition"
          className="code"
          value={text}
          onChange={(e) => setText(e.target.value)}
          spellCheck={false}
        />
        <div className="hint">
          Available step types:{" "}
          {connectors.map((c) => (
            <span key={c.type} className="badge type" style={{ marginRight: 6 }} title={c.description}>
              {c.type}
            </span>
          ))}
        </div>
        <div className="form-actions">
          <button className="primary" onClick={save} disabled={saving}>
            {saving ? "Saving…" : id ? "Save changes" : "Create workflow"}
          </button>
          <button onClick={() => navigate("/workflows")}>Cancel</button>
        </div>
      </div>
    </>
  );
}
