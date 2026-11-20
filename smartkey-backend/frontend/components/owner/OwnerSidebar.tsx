"use client";

import { useEffect, useState } from "react";
import { OwnerSectionId, sectionGroups } from "./owner-sections";

type Props = { active: OwnerSectionId; onSelect: (section: OwnerSectionId) => void };

export function OwnerSidebar({ active, onSelect }: Props) {
  const [open, setOpen] = useState(false);

  useEffect(() => {
    if (!open) return;
    function closeOnEscape(event: KeyboardEvent) {
      if (event.key === "Escape") setOpen(false);
    }
    window.addEventListener("keydown", closeOnEscape);
    return () => window.removeEventListener("keydown", closeOnEscape);
  }, [open]);

  return <>
    <button type="button" className="button button-secondary owner-menu-toggle" aria-expanded={open} aria-controls="owner-sidebar" onClick={() => setOpen(!open)}>Meniu</button>
    {open && <div className="owner-sidebar-backdrop" data-testid="owner-sidebar-backdrop" onClick={() => setOpen(false)} />}
    <nav id="owner-sidebar" aria-label="Meniu proprietar" className={`owner-sidebar${open ? " owner-sidebar-open" : ""}`}>
      {sectionGroups.map((group) => <div key={group.title} className="owner-sidebar-group">
        <p className="eyebrow">{group.title}</p>
        <ul>{group.items.map(([id, title]) => <li key={id}>
          <button type="button" aria-current={active === id ? "page" : undefined}
            className={`owner-sidebar-item${active === id ? " owner-sidebar-item-active" : ""}`}
            onClick={() => { onSelect(id); setOpen(false); }}>{title}</button>
        </li>)}</ul>
      </div>)}
    </nav>
  </>;
}
