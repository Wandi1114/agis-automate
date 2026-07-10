import { NavLink, Navigate, Route, Routes } from "react-router-dom";
import WorkflowsPage from "./pages/WorkflowsPage";
import WorkflowEditorPage from "./pages/WorkflowEditorPage";
import RunsPage from "./pages/RunsPage";
import RunDetailPage from "./pages/RunDetailPage";
import ConnectionsPage from "./pages/ConnectionsPage";

export default function App() {
  return (
    <div className="layout">
      <aside className="sidebar">
        <div className="brand">
          <span className="brand-mark">⚡</span>
          <div>
            <div className="brand-name">Agis Automate</div>
            <div className="brand-sub">workflow platform</div>
          </div>
        </div>
        <nav>
          <NavLink to="/workflows">Workflows</NavLink>
          <NavLink to="/runs">Runs</NavLink>
          <NavLink to="/connections">Connections</NavLink>
        </nav>
        <div className="sidebar-footer">
          <a href="http://localhost:8025" target="_blank" rel="noreferrer">
            Mailpit ↗
          </a>
        </div>
      </aside>
      <main className="content">
        <Routes>
          <Route path="/" element={<Navigate to="/workflows" replace />} />
          <Route path="/workflows" element={<WorkflowsPage />} />
          <Route path="/workflows/new" element={<WorkflowEditorPage />} />
          <Route path="/workflows/:id/edit" element={<WorkflowEditorPage />} />
          <Route path="/runs" element={<RunsPage />} />
          <Route path="/runs/:id" element={<RunDetailPage />} />
          <Route path="/connections" element={<ConnectionsPage />} />
        </Routes>
      </main>
    </div>
  );
}
