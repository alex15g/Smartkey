import { expect, test, type Page } from "@playwright/test";
import { signInAsOwner } from "./session-helpers";

const cabinPath = "/p/pensiunea-codru/cabins/8bb06f87-4021-49e5-a7c7-7ed2e83bd52d";

async function openOwnerSection(page: Page, title: string) {
  const mobile = (page.viewportSize()?.width ?? 1280) < 1024;
  if (mobile) await page.getByRole("button", { name: "Meniu" }).click();
  await page.getByRole("navigation", { name: "Meniu proprietar" }).getByRole("button", { name: title }).click();
}

async function widths(page: Page, selector: string) {
  return page.locator(selector).evaluateAll((items) => items.map((item) => Math.round(item.getBoundingClientRect().width * 10) / 10));
}

test.describe("public calendar cells", () => {
  for (const [width, height] of [[390, 844], [320, 640], [1280, 800]]) {
    test(`the day cells stay equal and square at ${width}px`, async ({ page }) => {
      await page.setViewportSize({ width, height });
      await page.goto(cabinPath);
      const days = page.locator("button[aria-pressed][aria-label*=\":\"]");
      await expect(days.first()).toBeVisible();
      const boxes = await days.evaluateAll((items) => items.map((item) => {
        const box = item.getBoundingClientRect();
        return { width: box.width, height: box.height };
      }));
      expect(boxes.length).toBeGreaterThanOrEqual(28);
      for (const box of boxes) {
        expect(Math.abs(box.width - boxes[0].width)).toBeLessThanOrEqual(1);
        expect(Math.abs(box.width - box.height)).toBeLessThanOrEqual(1);
      }
      const overflow = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
      expect(overflow).toBeLessThanOrEqual(0);
    });
  }

  test("the day cells keep their shape when the text size is larger, like a browser zoom", async ({ page }) => {
    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto(cabinPath);
    await expect(page.locator("button[aria-pressed][aria-label*=\":\"]").first()).toBeVisible();
    await page.addStyleTag({ content: "html { font-size: 24px !important; }" });
    const boxes = await page.locator("button[aria-pressed][aria-label*=\":\"]").evaluateAll((items) => items.map((item) => {
      const box = item.getBoundingClientRect();
      return { width: box.width, height: box.height };
    }));
    for (const box of boxes) expect(Math.abs(box.width - boxes[0].width)).toBeLessThanOrEqual(1);
    const overflow = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
    expect(overflow).toBeLessThanOrEqual(0);
  });
});

test("the booking form shows an inline message when the check-out is not after the check-in", async ({ page }) => {
  await page.goto(cabinPath);
  //an enabled day means the page is hydrated, a value typed earlier would be lost
  await expect(page.locator("button[aria-pressed][aria-label*=\":\"]:not([disabled])").first()).toBeVisible();
  const checkIn = page.locator("#check-in");
  const checkOut = page.locator("#check-out");
  await checkIn.fill("2027-06-10");
  await expect(checkOut).toHaveAttribute("min", "2027-06-11");
  await checkOut.fill("2027-06-10");
  await expect(page.getByRole("alert").filter({ hasText: "Data de plecare trebuie să fie după data de sosire." })).toBeVisible();
  await expect(page.getByRole("button", { name: "Calculează prețul" })).toBeDisabled();
  await checkOut.fill("2027-06-12");
  await expect(page.getByRole("alert").filter({ hasText: "Data de plecare" })).toHaveCount(0);
});

test("the estimated arrival time offers whole hours only", async ({ page }) => {
  await page.goto(cabinPath);
  const options = await page.locator("#arrival-time option").allTextContents();
  expect(options).toHaveLength(25);
  expect(options.filter((option) => option !== "—").every((option) => /^\d\d:00$/.test(option))).toBe(true);
});

test.describe("owner time zone, hours and calendar", () => {
  test("the property form uses lists for the time zone and the check-in and check-out hours", async ({ page }) => {
    await signInAsOwner(page);
    await openOwnerSection(page, "Proprietate");
    const timezone = page.getByLabel(/Fus orar/);
    await expect(timezone).toHaveValue("Europe/Bucharest");
    await expect(page.getByLabel(/Ora check-in/)).toHaveValue("15:00");
    await expect(page.getByLabel(/Ora check-out/)).toHaveValue("11:00");
    expect(await page.getByLabel(/Ora check-in/).locator("option").allTextContents()).toHaveLength(24);
    expect(await timezone.locator("option").allTextContents()).toContain("UTC");
    await timezone.selectOption("Europe/London");
    await page.getByLabel(/Ora check-in/).selectOption("16:00");
    await expect(timezone).toHaveValue("Europe/London");
    await expect(page.getByLabel(/Ora check-in/)).toHaveValue("16:00");
  });

  for (const [width, height] of [[390, 844], [1280, 800]]) {
    test(`the owner calendar keeps equal day columns and scrolls inside its box at ${width}px`, async ({ page }) => {
      await page.setViewportSize({ width, height });
      await signInAsOwner(page);
      await openOwnerSection(page, "Calendar & rezervări");
      const table = page.getByTestId("owner-calendar-table");
      await expect(table).toBeVisible();
      const columns = await widths(page, "[data-testid=owner-calendar-table] colgroup col");
      expect(columns).toHaveLength(15);
      expect(new Set(columns.slice(1)).size).toBe(1);
      const headers = await widths(page, "[data-testid=owner-calendar-table] thead th");
      expect(Math.abs(headers[1] - columns[1])).toBeLessThanOrEqual(1);
      const overflow = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
      expect(overflow).toBeLessThanOrEqual(0);

      //a larger text size, like a browser zoom, scales the columns together and still does not scroll the page
      await page.addStyleTag({ content: "html { font-size: 22px !important; }" });
      const zoomed = await widths(page, "[data-testid=owner-calendar-table] colgroup col");
      expect(new Set(zoomed.slice(1)).size).toBe(1);
      expect(zoomed[1]).toBeGreaterThan(columns[1]);
      const zoomedOverflow = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
      expect(zoomedOverflow).toBeLessThanOrEqual(0);
    });
  }

  test("the external availability check shows an inline message for a reversed period", async ({ page }) => {
    await signInAsOwner(page);
    await openOwnerSection(page, "Verificator extern");
    await page.getByLabel("Check-in", { exact: true }).fill("2027-06-10");
    await expect(page.getByLabel("Check-out", { exact: true })).toHaveAttribute("min", "2027-06-11");
    await page.getByLabel("Check-out", { exact: true }).fill("2027-06-09");
    await expect(page.getByRole("alert").filter({ hasText: "Data de check-out trebuie să fie după data de check-in." })).toBeVisible();
  });
});
