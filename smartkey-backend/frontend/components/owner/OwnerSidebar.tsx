"use client";

import { useEffect, useRef, useState } from "react";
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

//onNavigated runs after a section is chosen from the mobile drawer, the page uses it to move to the new content
//pendingCount marks the reservations item when requests wait for a decision
type Props = { active: OwnerSectionId; onSelect: (section: OwnerSectionId) => void; onNavigated?: () => void; pendingCount?: number };

export function OwnerSidebar({ active, onSelect, onNavigated, pendingCount = 0 }: Props) {
  const t = useT();
  const [open, setOpen] = useState(false);
  const toggleRef = useRef<HTMLButtonElement>(null);
  const navRef = useRef<HTMLElement>(null);
  const wasOpen = useRef(false);
  const focusMoved = useRef(false);

  //the drawer takes the focus when it opens and gives it back to the menu button when it closes
  useEffect(() => {
    if (open) navRef.current?.querySelector("button")?.focus();
    else if (wasOpen.current && !focusMoved.current) toggleRef.current?.focus();
    wasOpen.current = open;
    focusMoved.current = false;
  }, [open]);

  function choose(id: OwnerSectionId) {
    onSelect(id);
    if (open) {
      focusMoved.current = true;
      onNavigated?.();
    }
    setOpen(false);
  }

  useEffect(() => {
    if (!open) return;
    function closeOnEscape(event: KeyboardEvent) {
      if (event.key === "Escape") setOpen(false);
    }
    window.addEventListener("keydown", closeOnEscape);
    return () => window.removeEventListener("keydown", closeOnEscape);
  }, [open]);

  return <>
    <button type="button" ref={toggleRef} className="button button-secondary owner-menu-toggle" aria-label={t("owner.menu")} aria-expanded={open} aria-controls="owner-sidebar" onClick={() => setOpen(!open)}><span>{t("owner.menu")}</span><span className="owner-menu-current" aria-hidden="true">{activeTitle(active, t)}</span></button>
    {open && <div className="owner-sidebar-backdrop" data-testid="owner-sidebar-backdrop" onClick={() => setOpen(false)} />}
    <nav id="owner-sidebar" ref={navRef} aria-label={t("owner.nav")} className={`owner-sidebar${open ? " owner-sidebar-open" : ""}`}>
      {sectionGroups.map((group) => <div key={group.titleKey} className="owner-sidebar-group">
        <p className="eyebrow">{t(group.titleKey)}</p>
        <ul>{group.items.map(([id, titleKey]) => <li key={id}>
          <button type="button" aria-current={active === id ? "page" : undefined}
            className={`owner-sidebar-item${active === id ? " owner-sidebar-item-active" : ""}`}
            onClick={() => choose(id)}>
            <span>{t(titleKey)}</span>
            {id === "reservations" && pendingCount > 0 && <>
              <span className="owner-sidebar-count" aria-hidden="true">{pendingCount}</span>
              <span className="sr-only">{t("owner.nav.pending", { count: pendingCount })}</span>
            </>}
          </button>
        </li>)}</ul>
      </div>)}
    </nav>
  </>;
}
