import type { DragEvent } from "react";
import {
  DND_TOOL,
  type DefinitionDoc,
  type ListLoc,
  type Selection,
  type StepDef,
  type StepLoc,
  catClassOf,
  formatSmart,
  iconOf,
  sameLoc,
  varTypeOf,
} from "./model";

interface Props {
  definition: DefinitionDoc;
  selection: Selection;
  /** Where a click on the palette will insert; set by clicking a "+" zone. */
  pendingInsert: StepLoc | null;
  onSelect: (selection: Selection) => void;
  onPendingInsert: (target: StepLoc | null) => void;
  onDropTool: (list: ListLoc, index: number, type: string) => void;
  onDelete: (loc: StepLoc) => void;
}

const TRIGGER_LABELS: Record<string, string> = {
  manual: "Run manually",
  cron: "On a schedule",
  webhook: "When a webhook is called",
};

export default function Canvas(props: Props) {
  const { definition, selection, onSelect } = props;
  const variables = Object.entries(definition.variables ?? {});

  return (
    <div className="canvas" onClick={() => onSelect(null)}>
      <div className="flow">
        <div
          className={`node trigger-node ${selection?.kind === "trigger" ? "selected" : ""}`}
          onClick={(e) => {
            e.stopPropagation();
            onSelect({ kind: "trigger" });
          }}
        >
          <span className="node-icon">⚡</span>
          <span>
            <span className="node-title">{TRIGGER_LABELS[definition.trigger.type] ?? definition.trigger.type}</span>
            <span className="node-sub mono">
              {definition.trigger.type === "cron" && definition.trigger.expression
                ? definition.trigger.expression
                : `trigger: ${definition.trigger.type}`}
            </span>
          </span>
        </div>

        <div
          className={`node variables-node ${selection?.kind === "variables" ? "selected" : ""}`}
          onClick={(e) => {
            e.stopPropagation();
            onSelect({ kind: "variables" });
          }}
        >
          <span className="node-icon">𝑥</span>
          <span>
            <span className="node-title">Variables</span>
            <span className="node-sub">
              {variables.length === 0
                ? "none defined — click to add"
                : variables.map(([k, v]) => `${k} (${varTypeOf(v)})`).join(", ")}
            </span>
          </span>
        </div>

        <StepList list={[]} steps={definition.steps} {...props} />
        {definition.steps.length === 0 && (
          <div className="canvas-hint">Drag a tool from the left onto the “+” above to add the first step.</div>
        )}
      </div>
    </div>
  );
}

function StepList({ list, steps, ...props }: Props & { list: ListLoc; steps: StepDef[] }) {
  return (
    <>
      <DropZone list={list} index={0} {...props} />
      {steps.map((step, i) => (
        <div key={`${step.id}-${i}`} className="flow-item">
          <StepCard step={step} loc={{ list, index: i }} {...props} />
          <DropZone list={list} index={i + 1} {...props} />
        </div>
      ))}
    </>
  );
}

function DropZone({ list, index, ...props }: Props & { list: ListLoc; index: number }) {
  const target: StepLoc = { list, index };
  const pending = props.pendingInsert !== null && sameLoc(props.pendingInsert, target);

  function accepts(e: DragEvent) {
    return e.dataTransfer.types.includes(DND_TOOL);
  }

  return (
    <div
      className={`drop-zone ${pending ? "pending" : ""}`}
      onClick={(e) => {
        e.stopPropagation();
        props.onPendingInsert(pending ? null : target);
      }}
      onDragOver={(e) => {
        if (accepts(e)) {
          e.preventDefault();
          e.currentTarget.classList.add("drag-over");
        }
      }}
      onDragLeave={(e) => e.currentTarget.classList.remove("drag-over")}
      onDrop={(e) => {
        e.preventDefault();
        e.currentTarget.classList.remove("drag-over");
        const type = e.dataTransfer.getData(DND_TOOL);
        if (type) {
          props.onDropTool(list, index, type);
        }
      }}
      title={pending ? "Click a tool in the palette to insert here" : "Drop a tool here, or click then pick a tool"}
    >
      <span className="drop-plus">+</span>
      {pending && <span className="drop-pending-label">pick a tool from the palette…</span>}
    </div>
  );
}

function StepCard({ step, loc, ...props }: Props & { step: StepDef; loc: StepLoc }) {
  const selected =
    props.selection?.kind === "step" && sameLoc(props.selection.loc, loc);

  const card = (
    <div
      className={`node step-node ${selected ? "selected" : ""}`}
      onClick={(e) => {
        e.stopPropagation();
        props.onSelect({ kind: "step", loc });
      }}
    >
      <span className={`node-icon tool-icon ${catClassOf(step.type)}`}>{iconOf(step.type)}</span>
      <span className="node-main">
        <span className="node-title mono">{step.id}</span>
        <span className="node-sub">
          <span className="badge type">{step.type}</span>
          {step.connection && <span className="node-connection mono">@{step.connection}</span>}
        </span>
        <span className="node-summary mono">{summarize(step)}</span>
      </span>
      <button
        className="node-delete"
        title="Delete step"
        onClick={(e) => {
          e.stopPropagation();
          props.onDelete(loc);
        }}
      >
        ×
      </button>
    </div>
  );

  if (step.type === "control.if") {
    return (
      <div className="control-block">
        {card}
        <div className="branches">
          <div className="branch">
            <div className="branch-title then">then</div>
            <StepList list={[...loc.list, loc.index, "then"]} steps={step.then ?? []} {...props} />
          </div>
          <div className="branch">
            <div className="branch-title else">else</div>
            <StepList list={[...loc.list, loc.index, "else"]} steps={step.else ?? []} {...props} />
          </div>
        </div>
      </div>
    );
  }

  if (step.type === "control.foreach") {
    return (
      <div className="control-block">
        {card}
        <div className="loop-body">
          <div className="branch-title loop">for each item</div>
          <StepList list={[...loc.list, loc.index, "steps"]} steps={step.steps ?? []} {...props} />
        </div>
      </div>
    );
  }

  return card;
}

function summarize(step: StepDef): string {
  if (step.type === "control.if") {
    return step.condition || "(no condition)";
  }
  if (step.type === "control.foreach") {
    return step.items || "(no items)";
  }
  if (step.type === "control.setVariable") {
    const name = formatSmart(step.inputs?.name);
    return name ? `${name} = ${formatSmart(step.inputs?.value)}` : "(no variable)";
  }
  const parts = Object.entries(step.inputs ?? {})
    .filter(([, v]) => formatSmart(v) !== "")
    .slice(0, 3)
    .map(([k, v]) => `${k}: ${truncate(formatSmart(v), 32)}`);
  return parts.join("  ·  ") || "(no inputs yet)";
}

function truncate(s: string, max: number): string {
  return s.length > max ? `${s.slice(0, max - 1)}…` : s;
}
