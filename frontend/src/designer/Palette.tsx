import { useMemo, useState } from "react";
import type { ConnectorInfo } from "../types";
import { DND_TOOL, catClassOf, categoryOf, iconOf, labelOf } from "./model";

interface Props {
  connectors: ConnectorInfo[];
  onAdd: (connector: ConnectorInfo) => void;
}

/**
 * Every step type the platform knows, grouped per module in collapsible
 * sections. Items can be dragged onto a canvas drop zone or clicked to insert
 * at the pending "+" spot (or the end of the workflow).
 */
export default function Palette({ connectors, onAdd }: Props) {
  const [query, setQuery] = useState("");
  const [collapsed, setCollapsed] = useState<Record<string, boolean>>({});
  const searching = query.trim() !== "";

  const groups = useMemo(() => {
    const q = query.trim().toLowerCase();
    const matching = connectors.filter(
      (c) =>
        !q ||
        labelOf(c.type).toLowerCase().includes(q) ||
        c.type.toLowerCase().includes(q) ||
        c.description.toLowerCase().includes(q),
    );
    const byCategory = new Map<string, ConnectorInfo[]>();
    for (const c of matching) {
      const cat = categoryOf(c.type);
      byCategory.set(cat, [...(byCategory.get(cat) ?? []), c]);
    }
    return [...byCategory.entries()];
  }, [connectors, query]);

  return (
    <aside className="palette">
      <div className="palette-head">
        <h3>Tools</h3>
        <input
          type="search"
          placeholder="Search tools…"
          value={query}
          onChange={(e) => setQuery(e.target.value)}
        />
      </div>
      <div className="palette-groups">
        {groups.map(([category, items]) => {
          const open = searching || !collapsed[category];
          return (
            <div key={category} className="palette-group">
              <button
                className="palette-group-head"
                onClick={() => setCollapsed((c) => ({ ...c, [category]: !c[category] }))}
              >
                <span className={`chevron ${open ? "open" : ""}`}>▸</span>
                <span className="palette-group-name">{category}</span>
                <span className="palette-group-count">{items.length}</span>
              </button>
              {open &&
                items.map((c) => (
                  <div
                    key={c.type}
                    className="palette-item"
                    title={`${c.type} — ${c.description}\n\nDrag onto the canvas, or click to insert.`}
                    draggable
                    onDragStart={(e) => {
                      e.dataTransfer.setData(DND_TOOL, c.type);
                      e.dataTransfer.effectAllowed = "copy";
                    }}
                    onClick={() => onAdd(c)}
                  >
                    <span className={`tool-icon ${catClassOf(c.type)}`}>{iconOf(c.type)}</span>
                    <span className="palette-item-body">
                      <span className="palette-item-name">{labelOf(c.type)}</span>
                      <span className="palette-item-desc">{c.description}</span>
                    </span>
                  </div>
                ))}
            </div>
          );
        })}
        {groups.length === 0 && <div className="palette-empty">No tools match “{query}”.</div>}
      </div>
    </aside>
  );
}
