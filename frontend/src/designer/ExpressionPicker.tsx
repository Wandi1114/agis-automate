import { useEffect, useRef, useState } from "react";
import type { ConnectorInfo } from "../types";
import {
  type DefinitionDoc,
  type StepLoc,
  catClassOf,
  foreachAncestors,
  iconOf,
  labelOf,
  parseItemsSource,
  stepsBefore,
  varTypeOf,
} from "./model";
import { itemFieldsAt, schemaFields, stepSchema } from "./schema";

export interface PickerContext {
  definition: DefinitionDoc;
  connectors: ConnectorInfo[];
  loc: StepLoc;
}

interface Props extends PickerContext {
  onInsert: (token: string) => void;
}

/**
 * Dropdown of everything a field can reference at this point of the workflow:
 * declared variables, the trigger payload, the enclosing loop's item/index,
 * and each earlier step's outputs (from the connector catalog). Picking a row
 * inserts the {{…}} token, so users never have to type references by hand.
 * Dynamic JSON outputs (body, whole responses) offer a ".…" affix to append a
 * path inside the JSON.
 */
export default function ExpressionPicker({ definition, connectors, loc, onInsert }: Props) {
  const [open, setOpen] = useState(false);
  const [extending, setExtending] = useState<string | null>(null);
  const [path, setPath] = useState("");
  const ref = useRef<HTMLSpanElement>(null);

  useEffect(() => {
    if (!open) {
      return;
    }
    function onDown(e: MouseEvent) {
      if (ref.current && !ref.current.contains(e.target as Node)) {
        setOpen(false);
        setExtending(null);
      }
    }
    document.addEventListener("mousedown", onDown);
    return () => document.removeEventListener("mousedown", onDown);
  }, [open]);

  function insert(token: string) {
    onInsert(token);
    setOpen(false);
    setExtending(null);
    setPath("");
  }

  function commitExtend() {
    if (extending === null) {
      return;
    }
    const p = path.trim().replace(/^\.+/, "");
    insert(`{{${extending}${p ? "." + p : ""}}}`);
  }

  const variables = Object.entries(definition.variables ?? {});
  const before = stepsBefore(definition.steps, loc);
  const sourceSteps = before
    .map((s) => ({ step: s, connector: connectors.find((c) => c.type === s.type) }))
    .filter((s) => s.connector && s.connector.outputs.length > 0);

  const loops = foreachAncestors(definition.steps, loc);
  const nearestLoop = loops[loops.length - 1];
  let itemFields: string[] = [];
  if (nearestLoop) {
    const src = parseItemsSource(nearestLoop.items);
    const srcStep = src && before.find((s) => s.id === src.stepId);
    const srcConn = srcStep && connectors.find((c) => c.type === srcStep.type);
    if (src && srcConn && srcConn.itemsPath === src.path) {
      itemFields = srcConn.itemFields;
    }
    // A json.parse source knows its element structure from the schema.
    if (src && srcStep?.type === "json.parse") {
      const schema = stepSchema(srcStep.inputs);
      if (schema) {
        itemFields = itemFieldsAt(schema, src.path);
      }
    }
  }

  return (
    <span className="expr-picker" ref={ref}>
      <button type="button" className="expr-picker-btn" onClick={() => setOpen((o) => !o)}>
        ⚡ Insert ▾
      </button>
      {open && (
        <div className="expr-panel">
          <div className="expr-panel-body">
            {variables.length > 0 && (
              <div className="expr-section">
                <div className="expr-section-title">Variables</div>
                {variables.map(([name, v]) => (
                  <button key={name} type="button" className="expr-row" onClick={() => insert(`{{vars.${name}}}`)}>
                    <span className="expr-row-label mono">{name}</span>
                    <span className="expr-row-desc">{varTypeOf(v)}</span>
                  </button>
                ))}
              </div>
            )}

            {nearestLoop && (
              <div className="expr-section">
                <div className="expr-section-title">Loop · {nearestLoop.id}</div>
                <button type="button" className="expr-row" onClick={() => insert("{{item}}")}>
                  <span className="expr-row-label mono">item</span>
                  <span className="expr-row-desc">current element</span>
                </button>
                <button type="button" className="expr-row" onClick={() => insert("{{index}}")}>
                  <span className="expr-row-label mono">index</span>
                  <span className="expr-row-desc">position (0-based)</span>
                </button>
                {itemFields.map((f) => (
                  <button key={f} type="button" className="expr-row" onClick={() => insert(`{{item.${f}}}`)}>
                    <span className="expr-row-label mono">item.{f}</span>
                  </button>
                ))}
              </div>
            )}

            <div className="expr-section">
              <div className="expr-section-title">Trigger</div>
              <div className="expr-row-wrap">
                <button type="button" className="expr-row" onClick={() => insert("{{trigger}}")}>
                  <span className="expr-row-label mono">trigger</span>
                  <span className="expr-row-desc">whole payload</span>
                </button>
                <button
                  type="button"
                  className="expr-extend"
                  title="Reference a field inside the trigger payload"
                  onClick={() => {
                    setExtending("trigger");
                    setPath("");
                  }}
                >
                  .…
                </button>
              </div>
            </div>

            {sourceSteps.map(({ step, connector }) => {
              const parseSchema = step.type === "json.parse" ? stepSchema(step.inputs) : null;
              return (
              <div key={step.id} className="expr-section">
                <div className="expr-section-title">
                  <span className={`tool-icon sm ${catClassOf(step.type)}`}>{iconOf(step.type)}</span>
                  <span className="mono">{step.id}</span>
                  <span className="expr-section-sub">{labelOf(step.type)}</span>
                </div>
                {connector!.outputs.map((o) => {
                  const base = o.path ? `steps.${step.id}.${o.path}` : `steps.${step.id}`;
                  const dynamic =
                    o.path === "" || o.path === "body" || o.path === "headers" || connector!.itemsPath === o.path;
                  return (
                    <div key={o.path} className="expr-row-wrap">
                      <button type="button" className="expr-row" title={o.description} onClick={() => insert(`{{${base}}}`)}>
                        <span className="expr-row-label mono">{o.path || "output"}</span>
                        <span className="expr-row-desc">{o.description}</span>
                      </button>
                      {dynamic && (
                        <button
                          type="button"
                          className="expr-extend"
                          title="Reference a field inside this JSON"
                          onClick={() => {
                            setExtending(base);
                            setPath("");
                          }}
                        >
                          .…
                        </button>
                      )}
                    </div>
                  );
                })}
                {parseSchema &&
                  schemaFields(parseSchema).map((f) => (
                    <button
                      key={f.path}
                      type="button"
                      className="expr-row"
                      style={{ paddingLeft: 12 + f.depth * 14 }}
                      onClick={() => insert(`{{steps.${step.id}.${f.path}}}`)}
                    >
                      <span className="expr-row-label mono">{f.path}</span>
                      <span className="expr-row-desc">{f.type}</span>
                    </button>
                  ))}
              </div>
              );
            })}

            {sourceSteps.length === 0 && (
              <div className="expr-panel-hint">
                Steps placed before this one will show up here with their outputs.
              </div>
            )}
          </div>

          {extending !== null && (
            <div className="expr-extend-form">
              <div className="expr-extend-base mono">{`{{${extending}.`}<span className="expr-extend-ph">path</span>{"}}"}</div>
              <div className="expr-extend-row">
                <input
                  autoFocus
                  className="mono"
                  value={path}
                  placeholder="e.g. data.items[0].name"
                  onChange={(e) => setPath(e.target.value)}
                  onKeyDown={(e) => e.key === "Enter" && commitExtend()}
                />
                <button type="button" onClick={commitExtend}>Insert</button>
              </div>
            </div>
          )}
        </div>
      )}
    </span>
  );
}
