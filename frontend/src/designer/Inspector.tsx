import { useRef, useState } from "react";
import type { Connection, ConnectorInfo } from "../types";
import ExpressionPicker, { type PickerContext } from "./ExpressionPicker";
import {
  type DefinitionDoc,
  type Selection,
  type StepDef,
  type StepLoc,
  type TriggerDef,
  type VarType,
  VAR_NAME_RE,
  VAR_TYPES,
  coerceTo,
  detectKind,
  formatSmart,
  isExpression,
  labelOf,
  parseSmart,
  stepAt,
  varTypeOf,
} from "./model";
import { describeType, inferSchema, schemaFields, stepSchema } from "./schema";

interface Props {
  definition: DefinitionDoc;
  selection: Selection;
  connectors: ConnectorInfo[];
  connections: Connection[];
  onPatchStep: (loc: StepLoc, patch: Partial<StepDef>) => void;
  onPatchTrigger: (trigger: TriggerDef) => void;
  onSetVariables: (variables: Record<string, unknown> | undefined) => void;
  onMove: (loc: StepLoc, delta: -1 | 1) => void;
  onDelete: (loc: StepLoc) => void;
}

const MULTILINE_INPUTS = new Set(["body", "description", "html", "jql", "headers"]);

export default function Inspector(props: Props) {
  const { selection } = props;

  return (
    <aside className="inspector">
      {selection === null && (
        <div className="inspector-empty">
          Select the trigger, the variables card or a step on the canvas to configure it.
          <ExpressionHelp />
        </div>
      )}
      {selection?.kind === "trigger" && <TriggerInspector {...props} />}
      {selection?.kind === "variables" && <VariablesInspector {...props} />}
      {selection?.kind === "step" && <StepInspector {...props} loc={selection.loc} />}
    </aside>
  );
}

function ExpressionHelp() {
  return (
    <div className="expr-help">
      <div className="expr-help-title">Expressions</div>
      <code className="mono">{"{{trigger.…}}"}</code> trigger payload
      <code className="mono">{"{{steps.<id>.…}}"}</code> earlier step output
      <code className="mono">{"{{vars.<name>}}"}</code> your variables
      <code className="mono">{"{{item}} / {{index}}"}</code> inside a foreach
    </div>
  );
}

function TriggerInspector({ definition, onPatchTrigger }: Props) {
  const trigger = definition.trigger;
  return (
    <>
      <h3>Trigger</h3>
      <label>Type</label>
      <select
        value={trigger.type}
        onChange={(e) =>
          onPatchTrigger(e.target.value === "cron"
            ? { type: "cron", expression: trigger.expression ?? "0 */15 * * * *" }
            : { type: e.target.value })
        }
      >
        <option value="manual">manual — run from the UI/API</option>
        <option value="cron">cron — on a schedule</option>
        <option value="webhook">webhook — when a URL is called</option>
      </select>
      {trigger.type === "cron" && (
        <>
          <label>Cron expression</label>
          <input
            value={trigger.expression ?? ""}
            onChange={(e) => onPatchTrigger({ type: "cron", expression: e.target.value })}
            placeholder="0 */15 * * * *"
          />
          <div className="hint">Spring format: second minute hour day month weekday.</div>
        </>
      )}
      {trigger.type === "webhook" && (
        <div className="hint">A token URL is generated when you save; it is shown on the workflows list.</div>
      )}
    </>
  );
}

/* ---------- variables ---------- */

interface VarRow {
  key: number;
  name: string;
  type: VarType;
  value: unknown;
}

function VariablesInspector({ definition, onSetVariables }: Props) {
  const nextKey = useRef(0);
  const [rows, setRows] = useState<VarRow[]>(() =>
    Object.entries(definition.variables ?? {}).map(([name, value]) => ({
      key: nextKey.current++,
      name,
      type: varTypeOf(value),
      value,
    })),
  );

  function commit(next: VarRow[]) {
    setRows(next);
    const variables: Record<string, unknown> = {};
    for (const row of next) {
      if (row.name) {
        variables[row.name] = row.value;
      }
    }
    onSetVariables(Object.keys(variables).length === 0 ? undefined : variables);
  }

  function patchRow(key: number, patch: Partial<VarRow>) {
    commit(rows.map((r) => (r.key === key ? { ...r, ...patch } : r)));
  }

  const nameCounts = new Map<string, number>();
  for (const r of rows) {
    nameCounts.set(r.name, (nameCounts.get(r.name) ?? 0) + 1);
  }

  return (
    <>
      <h3>Variables</h3>
      <div className="hint" style={{ marginBottom: 12 }}>
        Declare a variable with a type and its starting value. Read it anywhere as{" "}
        <code className="mono">{"{{vars.<name>}}"}</code>; change it mid-run with a{" "}
        <strong>Set Variable</strong> step.
      </div>
      {rows.map((row) => {
        const nameError =
          row.name === ""
            ? "Give the variable a name — unnamed variables are not saved."
            : !VAR_NAME_RE.test(row.name)
              ? "Names may only use letters, digits and _, and must not start with a digit."
              : (nameCounts.get(row.name) ?? 0) > 1
                ? "Duplicate name — only the last definition is kept."
                : null;
        return (
          <div key={row.key} className="variable-card">
            <div className="variable-card-row">
              <input
                className={`mono ${nameError ? "invalid" : ""}`}
                value={row.name}
                placeholder="variable_name"
                onChange={(e) => patchRow(row.key, { name: e.target.value.trim() })}
              />
              <select
                value={row.type}
                onChange={(e) => {
                  const type = e.target.value as VarType;
                  patchRow(row.key, { type, value: coerceTo(row.value, type) });
                }}
              >
                {VAR_TYPES.map((t) => (
                  <option key={t.value} value={t.value}>{t.label}</option>
                ))}
              </select>
              <button
                className="danger"
                title="Remove variable"
                onClick={() => commit(rows.filter((r) => r.key !== row.key))}
              >
                ×
              </button>
            </div>
            {nameError && <div className="field-error">{nameError}</div>}
            <TypedValueEditor
              type={row.type}
              value={row.value}
              onChange={(value) => patchRow(row.key, { value })}
            />
          </div>
        );
      })}
      <button onClick={() => commit([...rows, { key: nextKey.current++, name: "", type: "text", value: "" }])}>
        + Add variable
      </button>
      <div className="hint">
        Starting values may also be expressions like <code className="mono">{"{{trigger.…}}"}</code>.
      </div>
    </>
  );
}

/** Value editor matching the variable's declared type. */
function TypedValueEditor({ type, value, onChange }: {
  type: VarType;
  value: unknown;
  onChange: (value: unknown) => void;
}) {
  switch (type) {
    case "boolean":
      return (
        <select
          value={value === true ? "true" : "false"}
          onChange={(e) => onChange(e.target.value === "true")}
        >
          <option value="false">false</option>
          <option value="true">true</option>
        </select>
      );
    case "number":
      return <NumberEditor value={value} onChange={onChange} />;
    case "json":
      return <JsonEditor value={value} onChange={onChange} />;
    default:
      return (
        <input
          value={typeof value === "string" ? value : formatSmart(value)}
          placeholder="value"
          onChange={(e) => onChange(e.target.value)}
        />
      );
  }
}

/** Keeps the raw text as a draft so partial input ("1.", "-") doesn't get mangled. */
function NumberEditor({ value, onChange }: { value: unknown; onChange: (value: unknown) => void }) {
  const [draft, setDraft] = useState(formatSmart(value));
  const bad = draft.trim() !== "" && !isExpression(draft) && !Number.isFinite(Number(draft));
  return (
    <>
      <input
        className={bad ? "invalid" : ""}
        inputMode="decimal"
        value={draft}
        placeholder="0"
        onChange={(e) => {
          const raw = e.target.value;
          setDraft(raw);
          if (raw.trim() === "" || isExpression(raw)) {
            onChange(raw);
          } else {
            const n = Number(raw);
            onChange(Number.isFinite(n) ? n : raw);
          }
        }}
      />
      {bad && <div className="field-error">Not a number — it will be saved as text.</div>}
    </>
  );
}

/** Drafted like NumberEditor: commits parsed JSON when valid, raw text otherwise. */
function JsonEditor({ value, onChange }: { value: unknown; onChange: (value: unknown) => void }) {
  const [draft, setDraft] = useState(() =>
    typeof value === "string" ? value : JSON.stringify(value, null, 2),
  );
  let error: string | null = null;
  if (draft.trim() !== "") {
    try {
      JSON.parse(draft);
    } catch (e) {
      error = (e as Error).message;
    }
  }
  return (
    <>
      <textarea
        className={`code-input ${error ? "invalid" : ""}`}
        rows={3}
        value={draft}
        placeholder='{ "key": "value" } or [1, 2, 3]'
        spellCheck={false}
        onChange={(e) => {
          const raw = e.target.value;
          setDraft(raw);
          try {
            onChange(JSON.parse(raw));
          } catch {
            onChange(raw);
          }
        }}
      />
      {error && <div className="field-error">Invalid JSON: {error}</div>}
    </>
  );
}

/* ---------- steps ---------- */

function StepInspector(props: Props & { loc: StepLoc }) {
  const { definition, loc, connectors, connections, onPatchStep, onMove, onDelete } = props;
  const step = stepAt(definition.steps, loc);
  if (!step) {
    return null;
  }
  const connector = connectors.find((c) => c.type === step.type);
  const variables = definition.variables ?? {};
  const picker: PickerContext = { definition, connectors, loc };

  function setInput(key: string, raw: string) {
    const inputs = { ...(step!.inputs ?? {}) };
    if (raw === "") {
      delete inputs[key];
    } else {
      inputs[key] = parseSmart(raw);
    }
    onPatchStep(loc, { inputs });
  }

  return (
    <>
      <div className="inspector-head">
        <h3>{labelOf(step.type)}</h3>
        <div className="row-actions">
          <button title="Move up" onClick={() => onMove(loc, -1)}>↑</button>
          <button title="Move down" onClick={() => onMove(loc, 1)}>↓</button>
          <button className="danger" title="Delete step" onClick={() => onDelete(loc)}>Delete</button>
        </div>
      </div>
      <div className="hint">{connector?.description ?? step.type}</div>
      {connector && connector.outputs.length > 0 && (
        <div className="returns-hint">
          Returns:
          {connector.outputs.map((o) => (
            <span key={o.path} className="badge type" title={o.description}>
              {o.path || "array"}
            </span>
          ))}
        </div>
      )}

      <label>Step id</label>
      <input
        value={step.id}
        onChange={(e) => onPatchStep(loc, { id: e.target.value })}
      />

      {connector?.connectionType && (
        <>
          <label>Connection ({connector.connectionType})</label>
          <select
            value={step.connection ?? ""}
            onChange={(e) => onPatchStep(loc, { connection: e.target.value || undefined })}
          >
            <option value="">— select a connection —</option>
            {connections
              .filter((c) => c.type === connector.connectionType)
              .map((c) => (
                <option key={c.name} value={c.name}>{c.name}</option>
              ))}
          </select>
        </>
      )}

      {step.type === "control.if" && (
        <>
          <SmartField
            label="Condition"
            multiline
            value={step.condition ?? ""}
            onChange={(raw) => onPatchStep(loc, { condition: raw })}
            placeholder="{{steps.fetch.status}} == 200 && {{vars.enabled}}"
            picker={picker}
          />
          <div className="hint">
            Operators: <span className="mono">== != &gt; &lt; &gt;= &lt;= contains</span>, combined with{" "}
            <span className="mono">&amp;&amp;</span> / <span className="mono">||</span>. Add steps to the
            then/else lanes on the canvas.
          </div>
        </>
      )}

      {step.type === "control.foreach" && (
        <>
          <SmartField
            label="Items (array expression)"
            value={step.items ?? ""}
            onChange={(raw) => onPatchStep(loc, { items: raw })}
            placeholder="{{steps.fetch.body.errors}}"
            picker={picker}
          />
          <div className="hint">
            Child steps see <code className="mono">{"{{item}}"}</code> and <code className="mono">{"{{index}}"}</code>.
          </div>
        </>
      )}

      {step.type === "control.setVariable" && (
        <SetVariableFields
          step={step}
          variables={variables}
          setInput={setInput}
          picker={picker}
        />
      )}

      {step.type === "json.parse" && (
        <JsonParseFields step={step} setInput={setInput} picker={picker} />
      )}

      {connector && !step.type.startsWith("control.") && step.type !== "json.parse" &&
        connector.inputs.map((key) => (
          <SmartField
            key={key}
            label={key}
            multiline={MULTILINE_INPUTS.has(key)}
            value={formatSmart(step.inputs?.[key])}
            onChange={(raw) => setInput(key, raw)}
            picker={picker}
          />
        ))}

      <ExpressionHelp />
    </>
  );
}

/**
 * The Parse JSON step: pick the unknown JSON (Content), then describe its
 * structure — paste a sample payload to generate the schema, or edit the
 * schema JSON directly. The extracted attributes are previewed below and
 * become this step's output structure for later steps.
 */
function JsonParseFields({ step, setInput, picker }: {
  step: StepDef;
  setInput: (key: string, raw: string) => void;
  picker: PickerContext;
}) {
  const [sampleOpen, setSampleOpen] = useState(false);
  const [sample, setSample] = useState("");
  const [sampleError, setSampleError] = useState<string | null>(null);
  // Remounts the schema editor when a schema is generated, so its draft refreshes.
  const [schemaKey, setSchemaKey] = useState(0);

  const schema = stepSchema(step.inputs);
  const fields = schema ? schemaFields(schema) : [];

  function generateFromSample() {
    try {
      const parsed = JSON.parse(sample);
      setInput("schema", JSON.stringify(inferSchema(parsed)));
      setSample("");
      setSampleError(null);
      setSampleOpen(false);
      setSchemaKey((k) => k + 1);
    } catch (e) {
      setSampleError((e as Error).message);
    }
  }

  return (
    <>
      <SmartField
        label="Content"
        multiline
        value={formatSmart(step.inputs?.content)}
        onChange={(raw) => setInput("content", raw)}
        placeholder='{{steps.fetch.body}}, {{trigger}}, or a raw JSON string'
        picker={picker}
      />
      <div className="hint">
        The unknown JSON to parse — an earlier step's output, the trigger payload, or pasted JSON.
      </div>

      <div className="field-label-row">
        <label>Schema (optional)</label>
        <button type="button" className="expr-picker-btn" onClick={() => setSampleOpen((o) => !o)}>
          {sampleOpen ? "Cancel" : "⚙ Generate from sample"}
        </button>
      </div>
      {sampleOpen && (
        <div className="schema-sample">
          <textarea
            autoFocus
            className={`code-input ${sampleError ? "invalid" : ""}`}
            rows={6}
            value={sample}
            placeholder='Paste an example of the JSON here, e.g. {"customer": {"name": "Ada"}, "orders": [{"id": 1}]}'
            spellCheck={false}
            onChange={(e) => {
              setSample(e.target.value);
              setSampleError(null);
            }}
          />
          {sampleError && <div className="field-error">Invalid JSON: {sampleError}</div>}
          <button type="button" onClick={generateFromSample} disabled={sample.trim() === ""}>
            Generate schema
          </button>
        </div>
      )}
      <JsonEditor
        key={schemaKey}
        value={step.inputs?.schema ?? ""}
        onChange={(value) =>
          setInput("schema", typeof value === "string" ? value : JSON.stringify(value))
        }
      />
      <div className="hint">
        The schema documents the structure and is validated at run time — a payload that
        doesn't match fails this step with a clear message.
      </div>

      {schema && (
        <div className="schema-structure">
          <div className="expr-section-title">
            Parsed structure · <span className="mono">{"{{steps." + step.id + ".<path>}}"}</span>
          </div>
          {schema.type === "array" && (
            <div className="schema-field">
              <span className="mono">(whole output)</span>
              <span className="badge type">{describeType(schema)}</span>
            </div>
          )}
          {fields.map((f) => (
            <div key={f.path} className="schema-field" style={{ paddingLeft: 4 + f.depth * 14 }}>
              <span className="mono">{f.path.split(".").pop()}</span>
              <span className="badge type">{f.type}</span>
            </div>
          ))}
          {fields.length === 0 && schema.type !== "array" && (
            <div className="hint">No attributes described yet — generate from a sample above.</div>
          )}
        </div>
      )}
    </>
  );
}

function SetVariableFields({ step, variables, setInput, picker }: {
  step: StepDef;
  variables: Record<string, unknown>;
  setInput: (key: string, raw: string) => void;
  picker: PickerContext;
}) {
  const names = Object.keys(variables);
  const chosen = formatSmart(step.inputs?.name);
  const declared: VarType | null = chosen && chosen in variables ? varTypeOf(variables[chosen]) : null;
  const rawValue = formatSmart(step.inputs?.value);
  const kind = detectKind(rawValue);
  const mismatch =
    declared && kind.varType && kind.varType !== declared
      ? `“${chosen}” is declared as ${declared}, but this value is ${kind.varType}.`
      : null;

  return (
    <>
      <label>Variable</label>
      <select value={chosen} onChange={(e) => setInput("name", e.target.value)}>
        <option value="">— select a variable —</option>
        {names.map((n) => (
          <option key={n} value={n}>
            {n} ({varTypeOf(variables[n])})
          </option>
        ))}
      </select>
      {names.length === 0 && (
        <div className="hint">No variables declared yet — click the Variables card on the canvas first.</div>
      )}
      <SmartField
        label="New value"
        value={rawValue}
        onChange={(raw) => setInput("value", raw)}
        placeholder='e.g. {{steps.fetch.body.count}} or "done"'
        picker={picker}
      />
      {mismatch && <div className="field-warning">{mismatch}</div>}
      {declared && !mismatch && (
        <div className="hint">“{chosen}” is a {declared} variable.</div>
      )}
    </>
  );
}

/**
 * Text field with smart parsing: shows how the value will be stored (text,
 * number, true/false, object, expression, …), warns about near-miss JSON, and
 * — when a picker context is given — offers the ⚡ Insert dropdown, which
 * splices the picked {{…}} token at the cursor.
 */
function SmartField({ label, value, multiline, placeholder, onChange, picker }: {
  label: string;
  value: string;
  multiline?: boolean;
  placeholder?: string;
  onChange: (raw: string) => void;
  picker?: PickerContext;
}) {
  const inputRef = useRef<HTMLInputElement | HTMLTextAreaElement | null>(null);
  const kind = detectKind(value);

  function insertToken(token: string) {
    const el = inputRef.current;
    const start = el?.selectionStart ?? value.length;
    const end = el?.selectionEnd ?? value.length;
    onChange(value.slice(0, start) + token + value.slice(end));
    requestAnimationFrame(() => el?.focus());
  }

  return (
    <div>
      <div className="field-label-row">
        <label>
          {label}
          {kind.label && <span className={`kind-badge ${kind.warn ? "warn" : ""}`}>{kind.label}</span>}
        </label>
        {picker && <ExpressionPicker {...picker} onInsert={insertToken} />}
      </div>
      {multiline ? (
        <textarea
          ref={(el) => { inputRef.current = el; }}
          rows={3}
          value={value}
          placeholder={placeholder}
          onChange={(e) => onChange(e.target.value)}
        />
      ) : (
        <input
          ref={(el) => { inputRef.current = el; }}
          value={value}
          placeholder={placeholder}
          onChange={(e) => onChange(e.target.value)}
        />
      )}
      {kind.warn && <div className="field-error">{kind.warn}</div>}
    </div>
  );
}
