import { expect, test } from "@playwright/test";
import { signInAsOwner } from "./session-helpers";

test("desktop shows the grouped sidebar and switches sections", async ({ page }) => {
  await signInAsOwner(page);
  const nav = page.getByRole("navigation", { name: "Meniu proprietar" });
  await expect(nav).toBeVisible();
  for (const group of ["Operare", "Proprietate & Tarife", "Acces & Dispozitive", "Financiar & Audit"]) {
    await expect(nav.getByText(group, { exact: true })).toBeVisible();
  }
  await expect(page.getByRole("button", { name: "Meniu", exact: true })).toBeHidden();
  await expect(nav.getByRole("button", { name: "Panou de control" })).toHaveAttribute("aria-current", "page");

  await nav.getByRole("button", { name: "Notificări" }).click();
  await expect(nav.getByRole("button", { name: "Notificări" })).toHaveAttribute("aria-current", "page");
  await expect(page.getByRole("heading", { name: "Notificări proprietar" })).toBeVisible();
});

test("mobile uses a drawer that closes after choosing a section", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await signInAsOwner(page);
  const nav = page.getByRole("navigation", { name: "Meniu proprietar" });
  await expect(nav).toBeHidden();

  const toggle = page.getByRole("button", { name: "Meniu", exact: true });
  await toggle.click();
  await expect(toggle).toHaveAttribute("aria-expanded", "true");
  await expect(nav).toBeVisible();

  await nav.getByRole("button", { name: "Dispozitive & mesaje" }).click();
  await expect(nav).toBeHidden();
  await expect(page.getByRole("heading", { name: "Mesaje către oaspeți" })).toBeVisible();

  await toggle.click();
  await page.keyboard.press("Escape");
  await expect(nav).toBeHidden();
});

test("the sidebar is hidden when printing", async ({ page }) => {
  await signInAsOwner(page);
  await page.emulateMedia({ media: "print" });
  await expect(page.getByRole("navigation", { name: "Meniu proprietar" })).toBeHidden();
});
