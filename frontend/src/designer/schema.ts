/**
 * JSON-Schema subset used by the json.parse step (the Power-Automate "Parse
 * JSON" shape): infer a schema from a pasted sample payload, and flatten a
 * schema into the attribute paths the expression picker offers as
 * {{steps.<id>.<path>}} tokens.
 */

export interface JsonSchema {
  type?: "object" | "array" | "string" | "number" | "integer" | "boolean" | "null";
  properties?: Record<string, JsonSchema>;
  items?: JsonSchema;
  required?: string[];
}

/** One attribute of a parsed payload, e.g. { path: "customer.name", type: "string" }. */
export interface SchemaField {
  path: string;
  type: string;
  /** Nesting depth, for tree-style indentation in the structure preview. */
  depth: number;
}

/** Infers a schema from a sample payload, unioning object keys across array elements. */
export function inferSchema(sample: unknown): JsonSchema {
  if (sample === null) return { type: "null" };
  if (typeof sample === "boolean") return { type: "boolean" };
  if (typeof sample === "string") return { type: "string" };
  if (typeof sample === "number") {
    return { type: Number.isInteger(sample) ? "integer" : "number" };
  }
  if (Array.isArray(sample)) {
    const schema: JsonSchema = { type: "array" };
    const items = mergeSchemas(sample.map(inferSchema));
    if (items) {
      schema.items = items;
    }
    return schema;
  }
  const properties: Record<string, JsonSchema> = {};
  for (const [key, value] of Object.entries(sample as Record<string, unknown>)) {
    properties[key] = inferSchema(value);
  }
  return { type: "object", properties };
}

/**
 * Merges the schemas of an array's elements: same-typed objects union their
 * properties (a key missing from some elements still shows up); mixed or empty
 * arrays fall back to the first element's schema / no items.
 */
function mergeSchemas(schemas: JsonSchema[]): JsonSchema | null {
  if (schemas.length === 0) {
    return null;
  }
  const first = schemas[0];
  if (!schemas.every((s) => s.type === first.type)) {
    return first;
  }
  if (first.type === "object") {
    const properties: Record<string, JsonSchema> = {};
    for (const s of schemas) {
      for (const [key, value] of Object.entries(s.properties ?? {})) {
        properties[key] = properties[key] ? (mergeSchemas([properties[key], value]) ?? value) : value;
      }
    }
    return { type: "object", properties };
  }
  if (first.type === "array") {
    const items = schemas.map((s) => s.items).filter((i): i is JsonSchema => !!i);
    const merged = mergeSchemas(items);
    return merged ? { type: "array", items: merged } : { type: "array" };
  }
  return first;
}

/** True when the value looks like a schema this module understands. */
export function isSchema(value: unknown): value is JsonSchema {
  return value !== null && typeof value === "object" && !Array.isArray(value);
}

/**
 * Every attribute a schema describes, depth-first — the "structure" of the
 * parsed payload. Objects recurse into dotted paths; arrays are listed as a
 * single field (their element fields are reached with [i] or a foreach).
 */
export function schemaFields(schema: JsonSchema, base = "", depth = 0): SchemaField[] {
  const fields: SchemaField[] = [];
  if (schema.type === "object" && schema.properties) {
    for (const [key, child] of Object.entries(schema.properties)) {
      const path = base ? `${base}.${key}` : key;
      fields.push({ path, type: describeType(child), depth });
      if (child.type === "object" && child.properties) {
        fields.push(...schemaFields(child, path, depth + 1));
      }
    }
  }
  return fields;
}

/** "array of object", "array of string", or just the type. */
export function describeType(schema: JsonSchema): string {
  if (schema.type === "array") {
    return schema.items?.type ? `array of ${schema.items.type}` : "array";
  }
  return schema.type ?? "any";
}

/** The sub-schema at a dotted path ("" is the schema itself), or null. */
export function schemaAt(schema: JsonSchema, path: string): JsonSchema | null {
  let current: JsonSchema = schema;
  for (const segment of path === "" ? [] : path.split(".")) {
    const next = current.properties?.[segment.replace(/\[\d+]$/, "")];
    if (!next) {
      return null;
    }
    current = segment.endsWith("]") && next.type === "array" && next.items ? next.items : next;
  }
  return current;
}

/**
 * When a schema (or the sub-schema at `path`) is an array of objects: the
 * element's fields as dotted paths, for {{item.<field>}} suggestions.
 */
export function itemFieldsAt(schema: JsonSchema, path: string): string[] {
  const at = schemaAt(schema, path);
  if (at?.type !== "array" || at.items?.type !== "object") {
    return [];
  }
  return schemaFields(at.items).map((f) => f.path);
}

/** The schema a json.parse step carries in inputs.schema, when usable. */
export function stepSchema(inputs: Record<string, unknown> | undefined): JsonSchema | null {
  const schema = inputs?.schema;
  return isSchema(schema) && (schema.type === "object" || schema.type === "array") ? schema : null;
}
