import { useCallback, useEffect, useState } from "react";
import { api } from "../api/client";
import type { Connection } from "../types";

const CONFIG_TEMPLATES: Record<string, string> = {
  SMTP: `{
  "host": "localhost",
  "port": 1025,
  "from": "bot@agis.local"
}`,
  IMAP: `{
  "host": "imap.example.com",
  "port": 993,
  "ssl": true,
  "username": "me@example.com",
  "password": "secret"
}`,
  JIRA: `{
  "siteUrl": "https://your-site.atlassian.net",
  "email": "me@example.com",
  "apiToken": "your-api-token"
}`,
  HTTP: `{
  "baseUrl": "https://api.example.com",
  "headers": { "Authorization": "Bearer token" }
}`,
};

export default function ConnectionsPage() {
  const [connections, setConnections] = useState<Connection[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [showForm, setShowForm] = useState(false);
  const [name, setName] = useState("");
  const [type, setType] = useState("SMTP");
  const [config, setConfig] = useState(CONFIG_TEMPLATES.SMTP);
  const [saving, setSaving] = useState(false);

  const reload = useCallback(() => {
    api.listConnections().then(setConnections).catch((e) => setError(e.message));
  }, []);

  useEffect(reload, [reload]);

  function pickType(newType: string) {
    setType(newType);
    setConfig(CONFIG_TEMPLATES[newType]);
  }

  async function save() {
    setError(null);
    let parsed: unknown;
    try {
      parsed = JSON.parse(config);
    } catch (e) {
      setError(`Config is not valid JSON: ${(e as Error).message}`);
      return;
    }
    setSaving(true);
    try {
      await api.createConnection(name, type, parsed);
      setShowForm(false);
      setName("");
      reload();
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setSaving(false);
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
            Named credentials for connectors. Steps reference them by name; secrets are stored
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
          <label htmlFor="conn-name">Name</label>
          <input
            id="conn-name"
            placeholder="e.g. local-mail, my-jira"
            value={name}
            onChange={(e) => setName(e.target.value)}
          />
          <label htmlFor="conn-type">Type</label>
          <select id="conn-type" value={type} onChange={(e) => pickType(e.target.value)}>
            <option>SMTP</option>
            <option>IMAP</option>
            <option>JIRA</option>
            <option>HTTP</option>
          </select>
          <label htmlFor="conn-config">Config (JSON)</label>
          <textarea
            id="conn-config"
            className="code"
            style={{ minHeight: 180 }}
            value={config}
            onChange={(e) => setConfig(e.target.value)}
            spellCheck={false}
          />
          <div className="form-actions">
            <button className="primary" onClick={save} disabled={saving || !name}>
              {saving ? "Saving…" : "Create connection"}
            </button>
          </div>
        </div>
      )}

      <div className="card">
        {connections.length === 0 ? (
          <div className="empty">No connections yet.</div>
        ) : (
          <table>
            <thead>
              <tr>
                <th>Name</th>
                <th>Type</th>
                <th>Config</th>
                <th style={{ textAlign: "right" }}>Actions</th>
              </tr>
            </thead>
            <tbody>
              {connections.map((connection) => (
                <tr key={connection.id}>
                  <td><strong>{connection.name}</strong></td>
                  <td><span className="badge type">{connection.type}</span></td>
                  <td className="mono">{JSON.stringify(connection.config)}</td>
                  <td>
                    <div className="row-actions">
                      <button className="danger" onClick={() => remove(connection)}>Delete</button>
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
