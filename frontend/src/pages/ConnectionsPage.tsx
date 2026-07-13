import { useCallback, useEffect, useState } from "react";
import { api } from "../api/client";
import type { Connection, TestResult } from "../types";

interface FieldSpec {
  key: string;
  label: string;
  kind: "text" | "password" | "number" | "boolean";
  placeholder?: string;
  help?: string;
  optional?: boolean;
  defaultValue?: string | number | boolean;
}

interface TypeSpec {
  id: Connection["type"];
  icon: string;
  title: string;
  blurb: string;
  fields: FieldSpec[];
  hasHeaders?: boolean;
}

const TYPES: TypeSpec[] = [
  {
    id: "SMTP",
    icon: "📤",
    title: "Send email",
    blurb: "An outgoing mail account, used by the Send Email step.",
    fields: [
      { key: "host", label: "Mail server", kind: "text", placeholder: "smtp.gmail.com", help: "Your email provider's outgoing (SMTP) server address." },
      { key: "port", label: "Port", kind: "number", defaultValue: 25, help: "Usually 25, 465 or 587 — your provider's help pages list it." },
      { key: "from", label: "Sender address", kind: "text", placeholder: "bot@yourcompany.com", help: "What recipients see on the “From” line." },
      { key: "username", label: "User name", kind: "text", optional: true, help: "Leave empty if the server doesn't require a sign-in (e.g. the local dev mail server)." },
      { key: "password", label: "Password", kind: "password", optional: true, help: "For Gmail, use an App Password — not your normal password." },
      { key: "tls", label: "Use a secure connection (STARTTLS)", kind: "boolean", defaultValue: false },
    ],
  },
  {
    id: "IMAP",
    icon: "📥",
    title: "Read a mailbox",
    blurb: "An incoming mail account, used by the Read Inbox step.",
    fields: [
      { key: "host", label: "Mail server", kind: "text", placeholder: "imap.gmail.com", help: "Your email provider's incoming (IMAP) server address." },
      { key: "port", label: "Port", kind: "number", defaultValue: 993, help: "Usually 993 (encrypted) or 143." },
      { key: "ssl", label: "Encrypted connection (SSL)", kind: "boolean", defaultValue: true },
      { key: "username", label: "Email address", kind: "text", placeholder: "you@company.com" },
      { key: "password", label: "Password", kind: "password", help: "For Gmail, use an App Password — not your normal password." },
    ],
  },
  {
    id: "JIRA",
    icon: "🎫",
    title: "Jira",
    blurb: "A Jira Cloud site, used by the Jira steps.",
    fields: [
      { key: "siteUrl", label: "Jira site address", kind: "text", placeholder: "https://your-team.atlassian.net" },
      { key: "email", label: "Email", kind: "text", placeholder: "you@company.com", help: "The email address you sign in to Jira with." },
      { key: "apiToken", label: "API token", kind: "password", help: "Create one at id.atlassian.com → Security → API tokens, then paste it here." },
    ],
  },
  {
    id: "HTTP",
    icon: "🌐",
    title: "Web service (API)",
    blurb: "Any web service — HTTP Request steps can send their requests through it.",
    fields: [
      { key: "baseUrl", label: "Base address", kind: "text", placeholder: "https://api.example.com", help: "Steps can then use short addresses like /orders/123." },
    ],
    hasHeaders: true,
  },
];

type FormValues = Record<string, string | number | boolean>;

function defaultsFor(spec: TypeSpec): FormValues {
  const values: FormValues = {};
  for (const f of spec.fields) {
    values[f.key] = f.defaultValue ?? (f.kind === "boolean" ? false : "");
  }
  return values;
}

function buildConfig(spec: TypeSpec, values: FormValues, headers: { k: string; v: string }[]): Record<string, unknown> {
  const config: Record<string, unknown> = {};
  for (const f of spec.fields) {
    const v = values[f.key];
    if (f.kind === "boolean") {
      config[f.key] = Boolean(v);
    } else if (f.kind === "number") {
      const n = Number(v);
      if (String(v).trim() !== "" && Number.isFinite(n)) {
        config[f.key] = n;
      }
    } else if (String(v).trim() !== "") {
      config[f.key] = String(v).trim();
    }
  }
  if (spec.hasHeaders) {
    const entries = headers.filter((h) => h.k.trim() !== "").map((h) => [h.k.trim(), h.v] as const);
    if (entries.length > 0) {
      config.headers = Object.fromEntries(entries);
    }
  }
  return config;
}

function missingRequired(spec: TypeSpec, values: FormValues): string[] {
  return spec.fields
    .filter((f) => !f.optional && f.kind !== "boolean" && String(values[f.key] ?? "").trim() === "")
    .map((f) => f.label);
}

function summaryOf(connection: Connection): string {
  const c = connection.config as Record<string, unknown>;
  switch (connection.type) {
    case "SMTP":
    case "IMAP":
      return `${c.host ?? "?"}:${c.port ?? "?"}`;
    case "JIRA":
      return String(c.siteUrl ?? "");
    case "HTTP":
      return String(c.baseUrl ?? "");
    default:
      return "";
  }
}

export default function ConnectionsPage() {
  const [connections, setConnections] = useState<Connection[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [showForm, setShowForm] = useState(false);
  const [name, setName] = useState("");
  const [spec, setSpec] = useState<TypeSpec>(TYPES[0]);
  const [values, setValues] = useState<FormValues>(() => defaultsFor(TYPES[0]));
  const [headers, setHeaders] = useState<{ k: string; v: string }[]>([]);
  const [saving, setSaving] = useState(false);
  const [testing, setTesting] = useState(false);
  const [testResult, setTestResult] = useState<TestResult | null>(null);
  const [rowResults, setRowResults] = useState<Record<string, TestResult | "testing">>({});

  const reload = useCallback(() => {
    api.listConnections().then(setConnections).catch((e) => setError(e.message));
  }, []);

  useEffect(reload, [reload]);

  function pickType(next: TypeSpec) {
    setSpec(next);
    setValues(defaultsFor(next));
    setHeaders([]);
    setTestResult(null);
  }

  function setValue(key: string, value: string | number | boolean) {
    setValues((v) => ({ ...v, [key]: value }));
    setTestResult(null);
  }

  const missing = missingRequired(spec, values);

  async function testDraft() {
    setTesting(true);
    setTestResult(null);
    try {
      setTestResult(await api.testConnection(spec.id, buildConfig(spec, values, headers)));
    } catch (e) {
      setTestResult({ ok: false, message: (e as Error).message });
    } finally {
      setTesting(false);
    }
  }

  async function save() {
    setError(null);
    setSaving(true);
    try {
      await api.createConnection(name, spec.id, buildConfig(spec, values, headers));
      setShowForm(false);
      setName("");
      pickType(TYPES[0]);
      reload();
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setSaving(false);
    }
  }

  async function testSaved(connection: Connection) {
    setRowResults((r) => ({ ...r, [connection.name]: "testing" }));
    try {
      const result = await api.testSavedConnection(connection.name);
      setRowResults((r) => ({ ...r, [connection.name]: result }));
    } catch (e) {
      setRowResults((r) => ({ ...r, [connection.name]: { ok: false, message: (e as Error).message } }));
    }
  }

  async function remove(connection: Connection) {
    if (!window.confirm(`Delete connection "${connection.name}"?`)) return;
    try {
      await api.deleteConnection(connection.name);
      reload();
    } catch (e) {
      setError((e as Error).message);
    }
  }

  return (
    <>
      <div className="page-header">
        <div>
          <h1>Connections</h1>
          <div className="page-sub">
            The accounts and services your workflows sign in to. Passwords and tokens are stored
            server-side and never shown again.
          </div>
        </div>
        <button className="primary" onClick={() => setShowForm((v) => !v)}>
          {showForm ? "Close" : "+ New connection"}
        </button>
      </div>

      {error && <div className="errors">{error}</div>}

      {showForm && (
        <div className="form-card" style={{ marginBottom: 18 }}>
          <label>What do you want to connect?</label>
          <div className="conn-type-grid">
            {TYPES.map((t) => (
              <button
                key={t.id}
                type="button"
                className={`conn-type-card ${spec.id === t.id ? "selected" : ""}`}
                onClick={() => pickType(t)}
              >
                <span className="conn-type-icon">{t.icon}</span>
                <span className="conn-type-title">{t.title}</span>
                <span className="conn-type-blurb">{t.blurb}</span>
              </button>
            ))}
          </div>

          <label htmlFor="conn-name">Connection name</label>
          <input
            id="conn-name"
            placeholder={spec.id === "JIRA" ? "e.g. company-jira" : "e.g. team-mailbox"}
            value={name}
            onChange={(e) => setName(e.target.value)}
          />
          <div className="hint">A short nickname — workflow steps refer to this account by it.</div>

          {spec.fields.map((f) =>
            f.kind === "boolean" ? (
              <label key={f.key} className="checkbox-row">
                <input
                  type="checkbox"
                  checked={Boolean(values[f.key])}
                  onChange={(e) => setValue(f.key, e.target.checked)}
                />
                {f.label}
              </label>
            ) : (
              <div key={f.key}>
                <label htmlFor={`f-${f.key}`}>
                  {f.label}
                  {f.optional && <span className="optional-tag">optional</span>}
                </label>
                <input
                  id={`f-${f.key}`}
                  type={f.kind === "password" ? "password" : f.kind === "number" ? "number" : "text"}
                  placeholder={f.placeholder}
                  value={String(values[f.key] ?? "")}
                  onChange={(e) => setValue(f.key, e.target.value)}
                />
                {f.help && <div className="hint">{f.help}</div>}
              </div>
            ),
          )}

          {spec.hasHeaders && (
            <>
              <label>
                Extra headers <span className="optional-tag">optional</span>
              </label>
              <div className="hint" style={{ marginBottom: 8 }}>
                Sent with every request — most services expect their key or token here, e.g.{" "}
                <span className="mono">Authorization</span> / <span className="mono">Bearer abc123</span>.
              </div>
              {headers.map((h, i) => (
                <div key={i} className="variable-card-row">
                  <input
                    placeholder="Header name (e.g. Authorization)"
                    value={h.k}
                    onChange={(e) => {
                      setHeaders(headers.map((x, j) => (j === i ? { ...x, k: e.target.value } : x)));
                      setTestResult(null);
                    }}
                  />
                  <input
                    placeholder="Value (e.g. Bearer abc123)"
                    value={h.v}
                    onChange={(e) => {
                      setHeaders(headers.map((x, j) => (j === i ? { ...x, v: e.target.value } : x)));
                      setTestResult(null);
                    }}
                  />
                  <button className="danger" title="Remove header" onClick={() => setHeaders(headers.filter((_, j) => j !== i))}>
                    ×
                  </button>
                </div>
              ))}
              <button onClick={() => setHeaders([...headers, { k: "", v: "" }])}>+ Add header</button>
            </>
          )}

          {testResult && (
            <div className={`test-result ${testResult.ok ? "ok" : "fail"}`}>
              {testResult.ok ? "✓" : "✕"} {testResult.message}
            </div>
          )}

          <div className="form-actions">
            <button onClick={testDraft} disabled={testing || missing.length > 0}>
              {testing ? "Testing…" : "Test connection"}
            </button>
            <button className="primary" onClick={save} disabled={saving || !name || missing.length > 0}>
              {saving ? "Saving…" : "Save connection"}
            </button>
            {missing.length > 0 && (
              <span className="hint" style={{ alignSelf: "center", margin: 0 }}>
                Still needed: {missing.join(", ")}
              </span>
            )}
          </div>
        </div>
      )}

      <div className="card">
        {connections.length === 0 ? (
          <div className="empty">No connections yet — click “+ New connection” to add one.</div>
        ) : (
          <table>
            <thead>
              <tr>
                <th>Name</th>
                <th>Type</th>
                <th>Server / site</th>
                <th style={{ textAlign: "right" }}>Actions</th>
              </tr>
            </thead>
            <tbody>
              {connections.map((connection) => {
                const rowResult = rowResults[connection.name];
                return (
                  <tr key={connection.id}>
                    <td><strong>{connection.name}</strong></td>
                    <td><span className="badge type">{connection.type}</span></td>
                    <td className="mono">
                      {summaryOf(connection)}
                      {rowResult && rowResult !== "testing" && (
                        <div className={`test-result inline ${rowResult.ok ? "ok" : "fail"}`}>
                          {rowResult.ok ? "✓" : "✕"} {rowResult.message}
                        </div>
                      )}
                    </td>
                    <td>
                      <div className="row-actions">
                        <button onClick={() => testSaved(connection)} disabled={rowResult === "testing"}>
                          {rowResult === "testing" ? "Testing…" : "Test"}
                        </button>
                        <button className="danger" onClick={() => remove(connection)}>Delete</button>
                      </div>
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        )}
      </div>
    </>
  );
}
