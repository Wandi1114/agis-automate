import { useEffect, useState } from "react";
import { useNavigate, useParams } from "react-router-dom";
import { ApiError, api } from "../api/client";
import type { Connection, ConnectorInfo, FieldError } from "../types";
import Palette from "../designer/Palette";
import Canvas from "../designer/Canvas";
import Inspector from "../designer/Inspector";
import {
  type DefinitionDoc,
  type ListLoc,
  type Selection,
  type StepDef,
  type StepLoc,
  type TriggerDef,
  collectIds,
  createStep,
  emptyDefinition,
  insertStep,
  moveStep,
  normalizeDefinition,
  patchStep,
  removeStep,
} from "../designer/model";

export default function WorkflowEditorPage() {
  const { id } = useParams();
  const navigate = useNavigate();

  const [definition, setDefinition] = useState<DefinitionDoc>(emptyDefinition);
  const [selection, setSelection] = useState<Selection>(null);
  const [pendingInsert, setPendingInsert] = useState<StepLoc | null>(null);
  const [connectors, setConnectors] = useState<ConnectorInfo[]>([]);
  const [connections, setConnections] = useState<Connection[]>([]);
  const [errors, setErrors] = useState<FieldError[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);
  const [loading, setLoading] = useState(Boolean(id));

  // JSON view: null = designer, string = the JSON being edited.
  const [jsonText, setJsonText] = useState<string | null>(null);

  useEffect(() => {
    api.listConnectors().then(setConnectors).catch(() => {});
    api.listConnections().then(setConnections).catch(() => {});
    if (id) {
      api
        .getWorkflow(id)
        .then((wf) => setDefinition(normalizeDefinition(wf.definition)))
        .catch((e) => setError(e.message))
        .finally(() => setLoading(false));
    }
  }, [id]);

  function addStep(connector: ConnectorInfo, at?: StepLoc) {
    const target = at ?? pendingInsert ?? { list: [], index: definition.steps.length };
    const step = createStep(connector, collectIds(definition.steps));
    setDefinition((d) => ({ ...d, steps: insertStep(d.steps, target.list, target.index, step) }));
    setPendingInsert(null);
    setSelection({ kind: "step", loc: target });
  }

  function handleDropTool(list: ListLoc, index: number, type: string) {
    const connector = connectors.find((c) => c.type === type);
    if (connector) {
      addStep(connector, { list, index });
    }
  }

  function handlePatchStep(loc: StepLoc, patch: Partial<StepDef>) {
    setDefinition((d) => ({ ...d, steps: patchStep(d.steps, loc, patch) }));
  }

  function handlePatchTrigger(trigger: TriggerDef) {
    setDefinition((d) => ({ ...d, trigger }));
  }

  function handleSetVariables(variables: Record<string, unknown> | undefined) {
    setDefinition((d) => ({ ...d, variables }));
  }

  function handleMove(loc: StepLoc, delta: -1 | 1) {
    setDefinition((d) => ({ ...d, steps: moveStep(d.steps, loc, delta) }));
    const target = loc.index + delta;
    if (target >= 0) {
      setSelection({ kind: "step", loc: { list: loc.list, index: target } });
    }
  }

  function handleDelete(loc: StepLoc) {
    setDefinition((d) => ({ ...d, steps: removeStep(d.steps, loc) }));
    setSelection(null);
    setPendingInsert(null);
  }

  function toggleJsonView() {
    if (jsonText === null) {
      setJsonText(JSON.stringify(definition, null, 2));
    } else {
      try {
        setDefinition(normalizeDefinition(JSON.parse(jsonText)));
        setJsonText(null);
        setError(null);
      } catch (e) {
        setError(`Not valid JSON: ${(e as Error).message}`);
      }
    }
  }

  async function save() {
    setErrors([]);
    setError(null);

    let doc: unknown = definition;
    if (jsonText !== null) {
      try {
        doc = JSON.parse(jsonText);
      } catch (e) {
        setError(`Not valid JSON: ${(e as Error).message}`);
        return;
      }
    }

    setSaving(true);
    try {
      if (id) {
        await api.updateWorkflow(id, doc);
      } else {
        await api.createWorkflow(doc);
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

  if (loading) {
    return <div className="empty">Loading workflow…</div>;
  }

  return (
    <div className="designer-page">
      <div className="designer-toolbar">
        <input
          className="workflow-name"
          value={definition.name}
          placeholder="workflow name"
          onChange={(e) => setDefinition((d) => ({ ...d, name: e.target.value }))}
        />
        <div className="row-actions">
          <button onClick={toggleJsonView}>{jsonText === null ? "View JSON" : "Back to designer"}</button>
          <button onClick={() => navigate("/workflows")}>Cancel</button>
          <button className="primary" onClick={save} disabled={saving}>
            {saving ? "Saving…" : id ? "Save changes" : "Create workflow"}
          </button>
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

      {jsonText !== null ? (
        <div className="form-card">
          <label htmlFor="definition">Definition (JSON)</label>
          <textarea
            id="definition"
            className="code"
            value={jsonText}
            onChange={(e) => setJsonText(e.target.value)}
            spellCheck={false}
          />
        </div>
      ) : (
        <div className="designer">
          <Palette connectors={connectors} onAdd={addStep} />
          <Canvas
            definition={definition}
            selection={selection}
            pendingInsert={pendingInsert}
            onSelect={(s) => {
              setSelection(s);
              if (s !== null) {
                setPendingInsert(null);
              }
            }}
            onPendingInsert={setPendingInsert}
            onDropTool={handleDropTool}
            onDelete={handleDelete}
          />
          <Inspector
            definition={definition}
            selection={selection}
            connectors={connectors}
            connections={connections}
            onPatchStep={handlePatchStep}
            onPatchTrigger={handlePatchTrigger}
            onSetVariables={handleSetVariables}
            onMove={handleMove}
            onDelete={handleDelete}
          />
        </div>
      )}
    </div>
  );
}
