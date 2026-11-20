import { expect, test } from "@playwright/test";
import { signInAsOwner } from "./session-helpers";

//set E2E_SHOT_DIR to also save screenshots for a visual review
const shotDir = process.env.E2E_SHOT_DIR;

const sections = ["Panou de control", "Calendar & rezervări", "Plăți", "Dispozitive & mesaje", "Cheltuieli & profit", "Notificări"];

async function openSection(page: import("@playwright/test").Page, title: string) {
  const mobile = (page.viewportSize()?.width ?? 1280) < 1024;
  if (mobile) await page.getByRole("button", { name: "Meniu" }).click();
  await page.getByRole("navigation", { name: "Meniu proprietar" }).getByRole("button", { name: title }).click();
}

for (const [width, height] of [[390, 844], [1280, 800]]) {
  test.describe(`owner portal at ${width}px`, () => {
    test.use({ viewport: { width, height } });

    test("no section scrolls the page sideways", async ({ page }) => {
      await signInAsOwner(page);
      for (const title of sections) {
        await openSection(page, title);
        await page.waitForTimeout(300);
        const overflow = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
        expect(overflow, title).toBeLessThanOrEqual(0);
        if (shotDir) await page.screenshot({ path: `${shotDir}/owner-${title.replace(/\W+/g, "-")}-${width}.png`, fullPage: true });
      }
    });
  });
}

test.describe("owner portal on a phone", () => {
  test.use({ viewport: { width: 390, height: 844 } });

  test("the menu bar stays visible while scrolling and names the open section", async ({ page }) => {
    await signInAsOwner(page);
    const toggle = page.getByRole("button", { name: "Meniu" });
    await expect(toggle).toContainText("Panou de control");
    await openSection(page, "Calendar & rezervări");
    await expect(toggle).toContainText("Calendar & rezervări");
    await page.evaluate(() => window.scrollTo(0, 700));
    await expect.poll(async () => (await toggle.boundingBox())?.y ?? 999).toBeLessThan(20);
  });

  test("the drawer takes the focus, gives it back, and a chosen section starts at the top", async ({ page }) => {
    await signInAsOwner(page);
    const toggle = page.getByRole("button", { name: "Meniu" });
    const nav = page.getByRole("navigation", { name: "Meniu proprietar" });
    await toggle.click();
    await expect(nav.getByRole("button").first()).toBeFocused();
    await page.keyboard.press("Escape");
    await expect(toggle).toBeFocused();

    await page.evaluate(() => window.scrollTo(0, 600));
    await expect.poll(() => page.evaluate(() => window.scrollY)).toBeGreaterThan(0);
    await toggle.click();
    await nav.getByRole("button", { name: "Plăți" }).click();
    await expect(page.locator("#owner-content")).toBeFocused();
    await expect.poll(() => page.evaluate(() => window.scrollY)).toBe(0);
  });

  test("wide tables scroll inside their own container", async ({ page }) => {
    await signInAsOwner(page);
    await openSection(page, "Plăți");
    const overflow = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
    expect(overflow).toBeLessThanOrEqual(0);
  });
});

test.describe("skip link", () => {
  test("is the first tab stop and moves the focus to the page content", async ({ page }) => {
    await page.goto("/login");
    await page.waitForLoadState("networkidle");
    await page.keyboard.press("Tab");
    const skip = page.getByRole("link", { name: "Sari la conținut" });
    await expect(skip).toBeFocused();
    await expect(skip).toBeInViewport();
    await page.keyboard.press("Enter");
    await expect(page.locator("#main-content")).toBeFocused();
  });
});

test.describe("owner feedback", () => {
  test("a failed request shows a toast with the alert role instead of a page banner", async ({ page }) => {
    await signInAsOwner(page);
    //the mock api has no expenses endpoint, so loading this section fails
    await page.getByRole("navigation", { name: "Meniu proprietar" }).getByRole("button", { name: "Cheltuieli & profit" }).click();
    const toast = page.getByTestId("toast").first();
    await expect(toast).toBeVisible();
    await expect(page.getByRole("alert").filter({ has: page.locator(".toast-message") }).first()).toBeVisible();
    await expect(page.locator("main > div > div[role=alert]")).toHaveCount(0);
    await toast.getByRole("button", { name: "Închide notificarea" }).click();
  });

  test("the toast area is not printed", async ({ page }) => {
    await signInAsOwner(page);
    await page.getByRole("navigation", { name: "Meniu proprietar" }).getByRole("button", { name: "Cheltuieli & profit" }).click();
    await expect(page.getByTestId("toast").first()).toBeVisible();
    await page.emulateMedia({ media: "print" });
    await expect(page.locator(".toast-viewport")).toHaveCSS("display", "none");
    await expect(page.getByRole("navigation", { name: "Meniu proprietar" })).toBeHidden();
  });
});
