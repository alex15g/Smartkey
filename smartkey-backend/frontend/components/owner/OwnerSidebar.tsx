"use client";

import { useEffect, useState } from "react";
import type { Translate } from "../../lib/i18n";
import { useT } from "../../lib/i18n/context";
import { OwnerSectionId, sectionGroups } from "./owner-sections";

//the title of the open section is shown on the sticky mobile bar
function activeTitle(id: OwnerSectionId, t: Translate) {
  for (const group of sectionGroups) {
    const found = group.items.find(([key]) => key === id);
    if (found) return t(found[1]);
  }
  return "";
}

type Props = { active: OwnerSectionId; onSelect: (section: OwnerSectionId) => void };

export function OwnerSidebar({ active, onSelect }: Props) {
  const t = useT();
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
    <button type="button" className="button button-secondary owner-menu-toggle" aria-label={t("owner.menu")} aria-expanded={open} aria-controls="owner-sidebar" onClick={() => setOpen(!open)}><span>{t("owner.menu")}</span><span className="owner-menu-current" aria-hidden="true">{activeTitle(active, t)}</span></button>
    {open && <div className="owner-sidebar-backdrop" data-testid="owner-sidebar-backdrop" onClick={() => setOpen(false)} />}
    <nav id="owner-sidebar" aria-label={t("owner.nav")} className={`owner-sidebar${open ? " owner-sidebar-open" : ""}`}>
      {sectionGroups.map((group) => <div key={group.titleKey} className="owner-sidebar-group">
        <p className="eyebrow">{t(group.titleKey)}</p>
        <ul>{group.items.map(([id, titleKey]) => <li key={id}>
          <button type="button" aria-current={active === id ? "page" : undefined}
            className={`owner-sidebar-item${active === id ? " owner-sidebar-item-active" : ""}`}
            onClick={() => { onSelect(id); setOpen(false); }}>{t(titleKey)}</button>
        </li>)}</ul>
      </div>)}
    </nav>
  </>;
}
