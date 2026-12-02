import { expect, test } from "@playwright/test";
import { signInAsOwner } from "./session-helpers";

test("owner portal displays an alert notification and marks it read", async ({ page }) => {
  await signInAsOwner(page);
  await page.getByRole("button", { name: "Notificări" }).click();
  await expect(page.getByRole("heading", { name: "Alertă dispozitiv: TAMPER" })).toBeVisible();
  await expect(page.getByText("Necitite: 1")).toBeVisible();
  await page.getByRole("button", { name: "Marchează ca citită" }).click();
  await expect(page.getByText("Necitite: 0")).toBeVisible();
  await expect(page.getByText(/email: PENDING/)).toBeVisible();
});

test("public visitor searches, quotes, requests a reservation, and views the guest page", async ({ page }) => {
  await page.goto("/p/pensiunea-codru");
  await expect(page.getByRole("heading", { name: "Pensiunea Codru" })).toBeVisible();
  await page.getByLabel("Sosire").fill("2027-06-01");
  await page.getByLabel("Plecare").fill("2027-06-03");
  await expect(page.getByLabel("Sosire")).toHaveValue("2027-06-01");
  await expect(page.getByLabel("Plecare")).toHaveValue("2027-06-03");
  await page.getByRole("button", { name: "Caută disponibilitate" }).click();
  await expect(page).toHaveURL(/\/p\/pensiunea-codru\/search\?/);
  await expect(page.getByText("Cabana Test").first()).toBeVisible();
  await page.goto("/p/pensiunea-codru/cabins/8bb06f87-4021-49e5-a7c7-7ed2e83bd52d?checkIn=2027-06-01&checkOut=2027-06-03&guests=2");
  await expect(page.getByRole("heading", { name: "Cabana Test" })).toBeVisible();
  await page.getByRole("button", { name: "Calculează prețul" }).click();
  await expect(page.getByText(/Estimare pentru 2 nopți/)).toBeVisible();
  await expect(page.getByText(/200/).first()).toBeVisible();
  await page.getByLabel("Nume complet").fill("Guest E2E");
  await page.getByLabel("Email").fill("guest@example.test");
  await page.getByLabel("Accept termenii sejurului.").check();
  await page.getByLabel("Accept politica de anulare.").check();
  await page.getByLabel("Accept notificarea de confidențialitate.").check();
  await page.getByRole("button", { name: "Trimite cererea de rezervare" }).click();
  await expect(page.getByRole("status")).toContainText("În așteptarea confirmării");
  await page.getByRole("link", { name: "Vezi cererea de rezervare" }).click();
  await expect(page).toHaveURL(/\/reservations\/e2e-token$/);
  await expect(page.getByRole("heading", { name: "Bun venit, Guest E2E" })).toBeVisible();
  await expect(page.getByText("Numerar la sosire")).toBeVisible();
  await expect(page.getByText(/\b\d{6}\b/)).toHaveCount(0);
});

test("cabin page selects a stay in the calendar and shows facility icons and the map link", async ({ page }) => {
  await page.goto("/p/pensiunea-codru/cabins/8bb06f87-4021-49e5-a7c7-7ed2e83bd52d");
  await expect(page.locator("svg[data-icon='wifi']")).toBeVisible();
  await expect(page.locator("svg[data-icon='spa']")).toBeVisible();
  await expect(page.getByRole("link", { name: "Deschide locația pe hartă" }))
    .toHaveAttribute("href", "https://www.openstreetmap.org/search?query=Bra%C8%99ov");

  //next month is always in the future, the mock blocks its days 20 and 21
  await page.getByRole("button", { name: "Luna următoare" }).click();
  await page.getByRole("button", { name: /^10 [^:]+: disponibil/ }).click();
  await page.getByRole("button", { name: /^12 [^:]+: disponibil/ }).click();
  const checkIn = await page.getByLabel("Sosire", { exact: true }).inputValue();
  const checkOut = await page.getByLabel("Plecare", { exact: true }).inputValue();
  expect(checkIn).toMatch(/^\d{4}-\d{2}-10$/);
  expect(checkOut).toMatch(/^\d{4}-\d{2}-12$/);
  await page.getByRole("button", { name: "Calculează prețul" }).click();
  await expect(page.getByText(/Estimare pentru 2 nopți/)).toBeVisible();

  await page.getByRole("button", { name: "Resetează selecția" }).click();
  await page.getByRole("button", { name: /^18 [^:]+: disponibil/ }).click();
  await page.getByRole("button", { name: /^22 [^:]+: disponibil/ }).click();
  await expect(page.getByText("Intervalul ales include date indisponibile.")).toBeVisible();
  await expect(page.getByLabel("Plecare", { exact: true })).toHaveValue("");
});

test("calendar stays usable when the first month answers after the next month", async ({ page }) => {
  //hold back every answer for the month shown first, whatever the real date is
  let firstMonth = "";
  await page.route("**/availability?*", async (route) => {
    const from = new URL(route.request().url()).searchParams.get("from") ?? "";
    firstMonth ||= from;
    if (from === firstMonth) await new Promise((done) => setTimeout(done, 3000));
    await route.continue();
  });
  await page.goto("/p/pensiunea-codru/cabins/8bb06f87-4021-49e5-a7c7-7ed2e83bd52d");
  await page.getByRole("button", { name: "Luna următoare" }).click();
  await page.getByRole("button", { name: /^10 [^:]+: disponibil/ }).click();
  //the slow answer of the first month arrives while the next month is shown
  await page.waitForTimeout(3500);
  await page.getByRole("button", { name: /^12 [^:]+: disponibil/ }).click();
  await expect(page.getByLabel("Plecare", { exact: true })).toHaveValue(/^\d{4}-\d{2}-12$/);
});

test("reservation retry after an uncertain response reuses the key across reloads", async ({ page }) => {
  const reservations = new Map<string, unknown>();
  let firstResponseFailed = false;
  const keys: string[] = [];
  await page.route("**/api/reservations", async (route) => {
    const request = route.request();
    const key = request.headers()["idempotency-key"];
    keys.push(key);
    const body = request.postDataJSON() as { guestEmail: string };
    if (!reservations.has(key)) reservations.set(key, body);
    if (body.guestEmail === "retry-e2e@example.test" && !firstResponseFailed) {
      firstResponseFailed = true;
      await route.fulfill({ status: 503, contentType: "application/json", body: JSON.stringify({ detail: "temporary response failure after reservation persistence" }) });
      return;
    }
    await route.fulfill({ status: 201, contentType: "application/json", body: JSON.stringify({ id: "e2e-reservation", status: "PENDING" }) });
  });
  const cabinUrl = "/p/pensiunea-codru/cabins/8bb06f87-4021-49e5-a7c7-7ed2e83bd52d?checkIn=2027-06-01&checkOut=2027-06-03&guests=2";
  await page.goto(cabinUrl);
  await page.getByLabel("Nume complet").fill("Guest Retry");
  await page.getByLabel("Email").fill("retry-e2e@example.test");
  await page.getByLabel("Accept termenii sejurului.").check();
  await page.getByLabel("Accept politica de anulare.").check();
  await page.getByLabel("Accept notificarea de confidențialitate.").check();
  await page.getByRole("button", { name: "Trimite cererea de rezervare" }).click();
  await expect(page.locator("p.error")).toContainText("temporary response failure");

  const saved = await page.evaluate(() => sessionStorage.getItem("smartkey:reservation:8bb06f87-4021-49e5-a7c7-7ed2e83bd52d"));
  expect(saved).not.toContain("retry-e2e@example.test");
  expect(saved).not.toContain("Guest Retry");

  await page.reload();
  await page.getByLabel("Nume complet").fill("Guest Retry");
  await page.getByLabel("Email").fill("retry-e2e@example.test");
  await page.getByLabel("Accept termenii sejurului.").check();
  await page.getByLabel("Accept politica de anulare.").check();
  await page.getByLabel("Accept notificarea de confidențialitate.").check();
  await page.getByRole("button", { name: "Trimite cererea de rezervare" }).click();
  await expect(page.getByRole("status")).toContainText("În așteptarea confirmării");

  expect(keys).toHaveLength(2);
  expect(keys[0]).toBeTruthy();
  expect(keys[1]).toBe(keys[0]);
  expect(reservations.size).toBe(1);
  expect(await page.evaluate(() => sessionStorage.getItem("smartkey:reservation:8bb06f87-4021-49e5-a7c7-7ed2e83bd52d")))
    .toBeNull();
});

test("guest asks for a late check-out and sees the request waiting for the owner", async ({ page }) => {
  await page.goto("/reservations/e2e-token");
  await page.getByLabel("Tip cerere").selectOption("LATE_CHECK_OUT");
  await page.getByLabel("Ora dorită").selectOption("23:00");
  await page.getByRole("button", { name: "Trimite cererea" }).click();
  await expect(page.getByText("Ora cerută este prea departe de ora standard.")).toBeVisible();

  await page.getByLabel("Ora dorită").selectOption("12:00");
  await page.getByRole("button", { name: "Trimite cererea" }).click();
  await expect(page.getByText("Cererea a fost trimisă proprietarului.")).toBeVisible();
  await expect(page.getByText("În așteptarea proprietarului")).toBeVisible();
  await expect(page.getByText(/PIN/).first()).toBeVisible();
  await expect(page.getByText(/^\d{6}$/)).toHaveCount(0);
});

test("guest reservation page offers cancellation only when the API permits it", async ({ page }) => {
  await page.goto("/reservations/e2e-token");
  page.once("dialog", (dialog) => dialog.accept());
  await page.getByRole("button", { name: "Anulează rezervarea" }).click();
  await expect(page.getByRole("status")).toHaveText("Rezervarea a fost anulată.");
});

test("visitor switches the site to English and back to Romanian", async ({ page }) => {
  await page.goto("/p/pensiunea-codru");
  await expect(page.locator("html")).toHaveAttribute("lang", "ro");
  await page.getByRole("button", { name: "EN", exact: true }).click();
  await expect(page.getByRole("button", { name: "Search availability" })).toBeVisible();
  await expect(page.locator("html")).toHaveAttribute("lang", "en");
  await page.goto("/reservations/e2e-token");
  await expect(page.getByRole("heading", { name: "Welcome, Guest E2E" })).toBeVisible();
  await page.getByRole("button", { name: "RO", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Bun venit, Guest E2E" })).toBeVisible();
  await expect(page.locator("html")).toHaveAttribute("lang", "ro");
});

test("robots.txt blocks the private routes and sitemap.xml lists the public pages", async ({ request }) => {
  const robots = await (await request.get("/robots.txt")).text();
  for (const path of ["/owner", "/staff", "/reservations", "/cleaning", "/api", "/auth", "/login", "/team"]) {
    expect(robots).toContain(`Disallow: ${path}`);
  }
  expect(robots).toContain("Sitemap: ");
  const sitemap = await (await request.get("/sitemap.xml")).text();
  expect(sitemap).toContain("/p/pensiunea-codru</loc>");
  expect(sitemap).toContain("/p/pensiunea-codru/contact</loc>");
  expect(sitemap).toMatch(/\/p\/pensiunea-codru\/cabins\/[0-9a-f-]{36}<\/loc>/);
  expect(sitemap).not.toMatch(/\/(owner|staff|reservations|cleaning|login)/);
});

test("public pages are indexable and private pages are not", async ({ page }) => {
  await page.goto("/p/pensiunea-codru");
  await expect(page).toHaveTitle(/Pensiunea Codru/);
  await expect(page.locator('link[rel="canonical"]')).toHaveAttribute("href", /\/p\/pensiunea-codru$/);
  await expect(page.locator('meta[name="robots"]')).toHaveCount(0);
  await page.goto("/login");
  await expect(page.locator('meta[name="robots"]')).toHaveAttribute("content", /noindex/);
  await page.goto("/reservations/e2e-token");
  await expect(page.locator('meta[name="robots"]')).toHaveAttribute("content", /noindex/);
});
