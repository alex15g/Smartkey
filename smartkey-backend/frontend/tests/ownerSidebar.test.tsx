import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { OwnerSidebar } from "@/components/owner/OwnerSidebar";
import { sectionGroups } from "@/components/owner/owner-sections";
import { ro } from "@/lib/i18n/ro";

afterEach(() => cleanup());

describe("owner sidebar", () => {
  it("renders the four groups in order", () => {
    render(<OwnerSidebar active="overview" onSelect={() => undefined} />);
    const titles = Array.from(document.querySelectorAll(".owner-sidebar-group .eyebrow")).map((node) => node.textContent);
    expect(titles).toEqual(["Operare", "Proprietate & Tarife", "Acces & Dispozitive", "Financiar & Audit"]);
  });

  it("keeps every section reachable exactly once with its label", () => {
    render(<OwnerSidebar active="overview" onSelect={() => undefined} />);
    const nav = screen.getByRole("navigation", { name: "Meniu proprietar" });
    const expected = sectionGroups.flatMap((group) => group.items.map(([id, titleKey]) => [id, ro[titleKey]]));
    expect(expected).toHaveLength(22);
    expect(new Set(expected.map(([id]) => id)).size).toBe(22);
    for (const [, title] of expected) {
      expect(nav.querySelectorAll("button").length).toBe(22);
      expect(screen.getAllByRole("button", { name: title as string }).length).toBe(1);
    }
  });

  it("marks the active item and selects another one", () => {
    const onSelect = vi.fn();
    render(<OwnerSidebar active="payments" onSelect={onSelect} />);
    expect(screen.getByRole("button", { name: "Plăți" })).toHaveAttribute("aria-current", "page");
    expect(screen.getByRole("button", { name: "Notificări" })).not.toHaveAttribute("aria-current");
    fireEvent.click(screen.getByRole("button", { name: "Notificări" }));
    expect(onSelect).toHaveBeenCalledWith("notifications");
  });

  it("opens and closes the mobile drawer", () => {
    render(<OwnerSidebar active="overview" onSelect={() => undefined} />);
    const toggle = screen.getByRole("button", { name: "Meniu" });
    expect(toggle).toHaveAttribute("aria-expanded", "false");
    expect(screen.getByRole("navigation", { name: "Meniu proprietar" })).not.toHaveClass("owner-sidebar-open");

    fireEvent.click(toggle);
    expect(toggle).toHaveAttribute("aria-expanded", "true");
    expect(screen.getByRole("navigation", { name: "Meniu proprietar" })).toHaveClass("owner-sidebar-open");

    fireEvent.keyDown(window, { key: "Escape" });
    expect(toggle).toHaveAttribute("aria-expanded", "false");

    fireEvent.click(toggle);
    fireEvent.click(screen.getByTestId("owner-sidebar-backdrop"));
    expect(toggle).toHaveAttribute("aria-expanded", "false");
  });

  it("closes the drawer after choosing a section", () => {
    const onSelect = vi.fn();
    render(<OwnerSidebar active="overview" onSelect={onSelect} />);
    const toggle = screen.getByRole("button", { name: "Meniu" });
    fireEvent.click(toggle);
    fireEvent.click(screen.getByRole("button", { name: "Calendar & rezervări" }));
    expect(onSelect).toHaveBeenCalledWith("reservations");
    expect(toggle).toHaveAttribute("aria-expanded", "false");
  });
});
