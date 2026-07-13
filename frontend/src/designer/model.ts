import type { ConnectorInfo } from "../types";

/** A step as it appears in the definition document. */
export interface StepDef {
  id: string;
  type: string;
  inputs?: Record<string, unknown>;
  connection?: string;
  // control.if
  condition?: string;
  then?: StepDef[];
  else?: StepDef[];
  // control.foreach
  items?: string;
  steps?: StepDef[];
}

export interface TriggerDef {
  type: string;
  expression?: string;
}

export interface DefinitionDoc {
  name: string;
  trigger: TriggerDef;
  variables?: Record<string, unknown>;
  steps: StepDef[];
}

export type Branch = "then" | "else" | "steps";

/**
 * Location of a step list: alternating [index, branch, index, branch, ...] pairs
 * from the root steps array. [] is the root list itself.
 */
export type ListLoc = (number | Branch)[];

/** Location of a step: its containing list plus the index within it. */
export interface StepLoc {
  list: ListLoc;
  index: number;
}

export type Selection =
  | { kind: "step"; loc: StepLoc }
  | { kind: "trigger" }
  | { kind: "variables" }
  | null;

export function sameLoc(a: StepLoc, b: StepLoc): boolean {
  return a.index === b.index && a.list.length === b.list.length && a.list.every((s, i) => s === b.list[i]);
}

export function listAt(steps: StepDef[], list: ListLoc): StepDef[] {
  let current = steps;
  for (let i = 0; i < list.length; i += 2) {
    const step = current[list[i] as number];
    current = ((step?.[list[i + 1] as Branch] as StepDef[] | undefined) ?? []);
  }
  return current;
}

export function stepAt(steps: StepDef[], loc: StepLoc): StepDef | undefined {
  return listAt(steps, loc.list)[loc.index];
}

/** Immutably replaces the list at `list` with fn(list), cloning along the path. */
function mapList(steps: StepDef[], list: ListLoc, fn: (l: StepDef[]) => StepDef[]): StepDef[] {
  if (list.length === 0) {
    return fn(steps);
  }
  const index = list[0] as number;
  const branch = list[1] as Branch;
  return steps.map((s, i) =>
    i === index
      ? { ...s, [branch]: mapList((s[branch] as StepDef[] | undefined) ?? [], list.slice(2), fn) }
      : s,
  );
}

export function insertStep(steps: StepDef[], list: ListLoc, index: number, step: StepDef): StepDef[] {
  return mapList(steps, list, (l) => [...l.slice(0, index), step, ...l.slice(index)]);
}

export function removeStep(steps: StepDef[], loc: StepLoc): StepDef[] {
  return mapList(steps, loc.list, (l) => l.filter((_, i) => i !== loc.index));
}

export function patchStep(steps: StepDef[], loc: StepLoc, patch: Partial<StepDef>): StepDef[] {
  return mapList(steps, loc.list, (l) =>
    l.map((s, i) => (i === loc.index ? { ...s, ...patch } : s)),
  );
}

export function moveStep(steps: StepDef[], loc: StepLoc, delta: -1 | 1): StepDef[] {
  return mapList(steps, loc.list, (l) => {
    const target = loc.index + delta;
    if (target < 0 || target >= l.length) {
      return l;
    }
    const copy = [...l];
    [copy[loc.index], copy[target]] = [copy[target], copy[loc.index]];
    return copy;
  });
}

/**
 * Steps that run before the step at `loc`, in document (pre-order) order —
 * the data sources its expressions may reference. Includes ancestors and
 * steps in earlier branches; excludes the step itself and its descendants.
 */
export function stepsBefore(steps: StepDef[], loc: StepLoc): StepDef[] {
  const result: StepDef[] = [];
  function walk(list: StepDef[], path: ListLoc): boolean {
    const atTargetList = path.length === loc.list.length && path.every((s, i) => s === loc.list[i]);
    for (let i = 0; i < list.length; i++) {
      if (atTargetList && i === loc.index) {
        return true;
      }
      result.push(list[i]);
      for (const branch of ["then", "else", "steps"] as const) {
        const children = list[i][branch] as StepDef[] | undefined;
        if (Array.isArray(children) && walk(children, [...path, i, branch])) {
          return true;
        }
      }
    }
    return false;
  }
  walk(steps, []);
  return result;
}

/** The foreach steps the step at `loc` is nested inside, outermost first. */
export function foreachAncestors(steps: StepDef[], loc: StepLoc): StepDef[] {
  const result: StepDef[] = [];
  let list = steps;
  for (let i = 0; i + 1 < loc.list.length; i += 2) {
    const step = list[loc.list[i] as number];
    if (!step) {
      break;
    }
    if (step.type === "control.foreach" && loc.list[i + 1] === "steps") {
      result.push(step);
    }
    list = (step[loc.list[i + 1] as Branch] as StepDef[] | undefined) ?? [];
  }
  return result;
}

/**
 * When a foreach's items expression is exactly {{steps.<id>}} or
 * {{steps.<id>.<path>}}, returns the referenced step id and path so the
 * element's known fields can be offered as {{item.<field>}}.
 */
export function parseItemsSource(items: string | undefined): { stepId: string; path: string } | null {
  const m = /^\{\{\s*steps\.([A-Za-z0-9_-]+)(?:\.([^}\s]+))?\s*\}\}$/.exec(items ?? "");
  return m ? { stepId: m[1], path: m[2] ?? "" } : null;
}

export function collectIds(steps: StepDef[], into: Set<string> = new Set()): Set<string> {
  for (const s of steps) {
    into.add(s.id);
    for (const branch of ["then", "else", "steps"] as const) {
      const children = s[branch] as StepDef[] | undefined;
      if (Array.isArray(children)) {
        collectIds(children, into);
      }
    }
  }
  return into;
}

export function freshId(type: string, existing: Set<string>): string {
  const base = type.replace(/^[a-z]+\./, "").replace(/[^a-zA-Z0-9]+/g, "_");
  let n = 1;
  while (existing.has(`${base}_${n}`)) {
    n++;
  }
  return `${base}_${n}`;
}

export function createStep(connector: ConnectorInfo, existingIds: Set<string>): StepDef {
  const id = freshId(connector.type, existingIds);
  switch (connector.type) {
    case "control.if":
      return { id, type: connector.type, condition: "", then: [], else: [] };
    case "control.foreach":
      return { id, type: connector.type, items: "", steps: [] };
    case "control.setVariable":
      return { id, type: connector.type, inputs: { name: "", value: "" } };
    case "json.parse":
      return { id, type: connector.type, inputs: { content: "" } };
    default: {
      const inputs: Record<string, unknown> = {};
      if (connector.type === "http.request") {
        inputs.method = "GET";
      }
      return { id, type: connector.type, inputs };
    }
  }
}

/** Groups connector types for the palette. */
export function categoryOf(type: string): string {
  if (type.startsWith("control.")) return "Control & variables";
  if (type.startsWith("http.")) return "HTTP";
  if (type.startsWith("email.")) return "Email";
  if (type.startsWith("jira.")) return "Jira";
  if (type.startsWith("json.")) return "Data";
  return "Other";
}

export function iconOf(type: string): string {
  if (type === "control.if") return "🔀";
  if (type === "control.foreach") return "🔁";
  if (type === "control.setVariable") return "𝑥";
  if (type.startsWith("http.")) return "🌐";
  if (type.startsWith("email.")) return "✉️";
  if (type.startsWith("jira.")) return "🎫";
  if (type.startsWith("json.")) return "{}";
  return "🧩";
}

const TOOL_LABELS: Record<string, string> = {
  "http.request": "HTTP Request",
  "email.send": "Send Email",
  "email.readInbox": "Read Inbox",
  "jira.createIssue": "Create Issue",
  "jira.searchIssues": "Search Issues",
  "jira.addComment": "Add Comment",
  "control.if": "If / Else",
  "control.foreach": "For Each",
  "control.setVariable": "Set Variable",
  "json.parse": "Parse JSON",
};

/** Human-readable tool name; falls back to Title Casing the type's last segment. */
export function labelOf(type: string): string {
  const known = TOOL_LABELS[type];
  if (known) {
    return known;
  }
  const tail = (type.split(".").pop() ?? type).replace(/([a-z0-9])([A-Z])/g, "$1 $2");
  return tail.charAt(0).toUpperCase() + tail.slice(1);
}

/** CSS-class-safe category of a tool type, used for icon chip colors. */
export function catClassOf(type: string): string {
  const prefix = type.split(".")[0];
  return ["http", "email", "jira", "control", "json"].includes(prefix) ? prefix : "other";
}

/* ---------- variable types ---------- */

export type VarType = "text" | "number" | "boolean" | "json";

export const VAR_TYPES: { value: VarType; label: string }[] = [
  { value: "text", label: "Text" },
  { value: "number", label: "Number" },
  { value: "boolean", label: "True / false" },
  { value: "json", label: "JSON (object / array)" },
];

/** The type a stored JSON value belongs to. */
export function varTypeOf(value: unknown): VarType {
  if (typeof value === "number") return "number";
  if (typeof value === "boolean") return "boolean";
  if (value !== null && typeof value === "object") return "json";
  return "text";
}

export function isExpression(raw: string): boolean {
  return raw.includes("{{");
}

/** Variables are referenced as {{vars.<name>}}, so names must be identifiers. */
export const VAR_NAME_RE = /^[A-Za-z_][A-Za-z0-9_]*$/;

/** Best-effort conversion of an existing value when the user switches a variable's type. */
export function coerceTo(value: unknown, to: VarType): unknown {
  const raw = formatSmart(value);
  switch (to) {
    case "text":
      return raw;
    case "number": {
      if (isExpression(raw)) return raw;
      const n = Number(raw);
      return raw.trim() !== "" && Number.isFinite(n) ? n : "";
    }
    case "boolean":
      return raw === "true";
    case "json": {
      if (value !== null && typeof value === "object") return value;
      try {
        const parsed = JSON.parse(raw);
        return parsed !== null && typeof parsed === "object" ? parsed : {};
      } catch {
        return {};
      }
    }
  }
}

/**
 * How a smart-parsed text field will be stored: the badge label shown next to
 * the field, plus a warning when the input looks like a mistake.
 */
export function detectKind(raw: string): { label: string; varType: VarType | null; warn?: string } {
  const t = raw.trim();
  if (t === "") return { label: "", varType: null };
  if (isExpression(t)) return { label: "expression", varType: null };
  if (/^-?\d+(\.\d+)?$/.test(t)) return { label: "number", varType: "number" };
  if (t === "true" || t === "false") return { label: "true/false", varType: "boolean" };
  if (t === "null") return { label: "null", varType: null };
  if (/^[{[]/.test(t)) {
    try {
      JSON.parse(t);
      return { label: t.startsWith("{") ? "object" : "array", varType: "json" };
    } catch (e) {
      return {
        label: "invalid JSON",
        varType: null,
        warn: `Looks like JSON but doesn't parse (${(e as Error).message}) — it will be saved as plain text.`,
      };
    }
  }
  return { label: "text", varType: "text" };
}

/**
 * Field values are edited as text; numbers, booleans, null and {…}/[…]/"…"
 * literals are stored as JSON, anything else stays a string.
 */
export function parseSmart(raw: string): unknown {
  const t = raw.trim();
  if (t === "") {
    return "";
  }
  if (/^(true|false|null|-?\d+(\.\d+)?)$/.test(t) || /^[{["]/.test(t)) {
    try {
      return JSON.parse(t);
    } catch {
      return raw;
    }
  }
  return raw;
}

export function formatSmart(value: unknown): string {
  if (value === undefined) return "";
  return typeof value === "string" ? value : JSON.stringify(value);
}

export const DND_TOOL = "application/x-agis-tool";

export function emptyDefinition(): DefinitionDoc {
  return { name: "", trigger: { type: "manual" }, steps: [] };
}

/** Coerces a loaded definition (arbitrary JSON) into the shape the designer edits. */
export function normalizeDefinition(raw: unknown): DefinitionDoc {
  const doc = (raw && typeof raw === "object" ? raw : {}) as Record<string, unknown>;
  const trigger = (doc.trigger && typeof doc.trigger === "object" ? doc.trigger : { type: "manual" }) as TriggerDef;
  return {
    ...doc,
    name: typeof doc.name === "string" ? doc.name : "",
    trigger: { type: trigger.type ?? "manual", ...(trigger.expression ? { expression: trigger.expression } : {}) },
    variables:
      doc.variables && typeof doc.variables === "object" && !Array.isArray(doc.variables)
        ? (doc.variables as Record<string, unknown>)
        : undefined,
    steps: Array.isArray(doc.steps) ? (doc.steps as StepDef[]) : [],
  };
}
