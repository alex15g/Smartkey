import { expect, test } from "@playwright/test";

const cabinPath = "/p/pensiunea-codru/cabins/8bb06f87-4021-49e5-a7c7-7ed2e83bd52d";
const pages = [
  ["home", "/"],
  ["property", "/p/pensiunea-codru"],
  ["search", "/p/pensiunea-codru/search?checkIn=2027-06-01&checkOut=2027-06-03&guests=2"],
  ["cabin", cabinPath],
  ["contact", "/p/pensiunea-codru/contact"],
  ["guest", "/reservations/e2e-token"],
] as const;

//set E2E_SHOT_DIR to also save a screenshot of every page for a visual review
const shotDir = process.env.E2E_SHOT_DIR;

for (const [width, height] of [[390, 844], [1280, 800]]) {
  test.describe(`public pages at ${width}px`, () => {
    test.use({ viewport: { width, height } });

    for (const [name, path] of pages) {
      test(`${name} has no horizontal scroll and a usable header`, async ({ page }) => {
        await page.goto(path);
        await expect(page.getByRole("heading").first()).toBeVisible();
        await expect(page.getByRole("button", { name: "EN", exact: true })).toBeVisible();
        const overflow = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
        expect(overflow).toBeLessThanOrEqual(0);
        if (shotDir) await page.screenshot({ path: `${shotDir}/${name}-${width}.png`, fullPage: true });
      });
    }
  });
}

test("the body uses the self-hosted DM Sans font and headings use Fraunces", async ({ page }) => {
  await page.goto("/p/pensiunea-codru");
  const fonts = await page.evaluate(() => ({
    body: getComputedStyle(document.body).fontFamily,
    heading: getComputedStyle(document.querySelector("h1")!).fontFamily,
  }));
  expect(fonts.body).toMatch(/DM Sans/i);
  expect(fonts.heading).toMatch(/Fraunces/i);
});

test("the guest page shows the reservation and payment status as badges", async ({ page }) => {
  await page.goto("/reservations/e2e-token");
  const badges = page.locator(".badge");
  await expect(badges).toHaveCount(2);
  await expect(badges.first()).toHaveAttribute("data-status", /.+/);
  await expect(page.getByRole("status")).toHaveCount(0);
});

test("an unknown page shows the branded not found message", async ({ page }) => {
  const response = await page.goto("/p/does-not-exist");
  expect(response?.status()).toBe(404);
  await expect(page.getByRole("heading", { name: "Pagina nu a fost găsită" })).toBeVisible();
  await expect(page.getByRole("link", { name: "Înapoi la prima pagină" })).toBeVisible();
});
