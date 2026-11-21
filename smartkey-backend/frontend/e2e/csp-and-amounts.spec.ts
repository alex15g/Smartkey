import { expect, test, type Page } from "@playwright/test";
import { signInAsOwner } from "./session-helpers";

const cabinPath = "/p/pensiunea-codru/cabins/8bb06f87-4021-49e5-a7c7-7ed2e83bd52d";

//the policy is enforced, so every blocked resource shows up as a console error or a securitypolicyviolation event
function watchCsp(page: Page) {
  const violations: string[] = [];
  page.on("console", (message) => {
    const text = message.text();
    if (/content security policy|violates the following/i.test(text)) violations.push(text);
  });
  page.on("pageerror", (error) => {
    if (/content security policy/i.test(error.message)) violations.push(error.message);
  });
  return violations;
}

async function recordViolationEvents(page: Page) {
  await page.addInitScript(() => {
    (window as unknown as { __csp: string[] }).__csp = [];
    document.addEventListener("securitypolicyviolation", (event) => {
      (window as unknown as { __csp: string[] }).__csp.push(`${event.violatedDirective} ${event.blockedURI}`);
    });
  });
}

async function violationEvents(page: Page) {
  return page.evaluate(() => (window as unknown as { __csp?: string[] }).__csp ?? []);
}

test("every page is served with an enforced content security policy", async ({ request }) => {
  const response = await request.get("/");
  const headers = response.headers();
  expect(headers["content-security-policy"]).toContain("default-src 'self'");
  expect(headers["content-security-policy"]).toContain("frame-ancestors 'none'");
  expect(headers["content-security-policy-report-only"]).toBeUndefined();
});

for (const [name, path] of [
  ["home", "/"],
  ["property", "/p/pensiunea-codru"],
  ["search", "/p/pensiunea-codru/search?checkIn=2027-06-01&checkOut=2027-06-03&guests=2"],
  ["cabin", cabinPath],
  ["contact", "/p/pensiunea-codru/contact"],
  ["guest reservation", "/reservations/e2e-token"],
  ["login", "/login"],
  ["not found", "/p/does-not-exist"],
] as const) {
  test(`${name} page triggers no csp violation`, async ({ page }) => {
    const violations = watchCsp(page);
    await recordViolationEvents(page);
    await page.goto(path);
    await expect(page.getByRole("heading").first()).toBeVisible();
    //a late hydration or font error would show up a moment after the first paint
    await page.waitForLoadState("networkidle");
    expect(violations).toEqual([]);
    expect(await violationEvents(page)).toEqual([]);
  });
}

test("the owner portal triggers no csp violation after sign-in", async ({ page }) => {
  const violations = watchCsp(page);
  await recordViolationEvents(page);
  await signInAsOwner(page);
  await page.waitForLoadState("networkidle");
  expect(violations).toEqual([]);
  expect(await violationEvents(page)).toEqual([]);
});

test("the cabin card shows the starting price in Romanian and in English", async ({ page }) => {
  await page.goto("/p/pensiunea-codru/search?checkIn=2027-06-01&checkOut=2027-06-03&guests=2");
  await expect(page.getByTestId("cabin-starting-price").first()).toContainText(/De la\s+180,00\s+RON \/ noapte/);
  await page.getByRole("button", { name: "EN", exact: true }).click();
  await expect(page.getByTestId("cabin-starting-price").first()).toContainText(/From\s+RON\s*180\.00 \/ night/);
});

test("the guest page shows total, paid and amount due in Romanian and in English", async ({ page }) => {
  await page.goto("/reservations/e2e-token");
  await expect(page.getByRole("heading", { name: "Sume" })).toBeVisible();
  await expect(page.getByTestId("guest-amount-total")).toContainText(/600,00\s+RON/);
  await expect(page.getByTestId("guest-amount-paid")).toContainText(/200,00\s+RON/);
  await expect(page.getByTestId("guest-amount-due")).toContainText(/400,00\s+RON/);
  await page.getByRole("button", { name: "EN", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Amounts" })).toBeVisible();
  await expect(page.getByTestId("guest-amount-due")).toContainText(/RON\s*400\.00/);
});
