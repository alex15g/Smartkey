import { expect, test, type Page } from "@playwright/test";
import { ownerEmail, ownerPassword, signInAsOwner } from "./session-helpers";

const cabinId = "8bb06f87-4021-49e5-a7c7-7ed2e83bd52d";
const boxId = "b-e2e-bc";
//test only value, shown once by the mocked create answer
const pin = "87654321";

type StoredCode = {
  id: string; slotNumber: number; kind: string; label: string | null; status: string; needsReview: boolean; synced: boolean;
  validFrom: string; validUntil: string; usedAt: string | null; createdAt: string;
};

//the mock api answers only part of the endpoints, the key box routes are answered here
async function mockKeyBox(page: Page, initial: StoredCode[] = []) {
  let codes = initial;
  const counters = { creates: 0, revokes: 0, reviews: 0, syncs: 0 };
  const box = { id: boxId, deviceId: "box-e2e-bc", name: "Cutia BC", online: true, lastSeenAt: null, mode: "ONLINE", firmwareVersion: "1.0.0",
    slots: [{ slotNumber: 1, cabinId, keyState: "IN_BOX", doorState: "CLOSED" }] };
  await page.route((url) => url.pathname === "/api/key-boxes", (route) => route.fulfill({ json: [box] }));
  await page.route(`**/api/key-boxes/${boxId}/mqtt-credentials`, (route) => route.fulfill({
    json: { username: "box-e2e-bc", status: "ACTIVE", version: 1, issuedAt: null, revokedAt: null, lastError: null } }));
  await page.route(`**/api/key-boxes/${boxId}/backup-codes`, (route) => route.fulfill({ json: codes }));
  await page.route(`**/api/key-boxes/${boxId}/slots/1/backup-codes`, (route) => {
    counters.creates += 1;
    const body = route.request().postDataJSON() as { label?: string; validDays?: number };
    const created: StoredCode = { id: `code-${counters.creates}`, slotNumber: 1, kind: "BACKUP", label: body.label ?? null, status: "ACTIVE",
      needsReview: false, synced: false, validFrom: new Date().toISOString(), validUntil: "2099-01-01T00:00:00Z", usedAt: null, createdAt: new Date().toISOString() };
    codes = [created, ...codes];
    return route.fulfill({ status: 201, headers: { "Cache-Control": "no-store" },
      json: { id: created.id, slotNumber: 1, label: created.label, code: pin, validFrom: created.validFrom, validUntil: created.validUntil } });
  });
  await page.route(`**/api/key-boxes/${boxId}/backup-codes/*`, (route) => {
    counters.revokes += 1;
    const id = route.request().url().split("/").pop();
    codes = codes.map((item) => item.id === id ? { ...item, status: "REVOKED" } : item);
    return route.fulfill({ status: 204 });
  });
  await page.route(`**/api/key-boxes/${boxId}/backup-codes/*/review`, (route) => {
    counters.reviews += 1;
    codes = codes.map((item) => ({ ...item, needsReview: false }));
    return route.fulfill({ status: 204 });
  });
  await page.route(`**/api/key-boxes/${boxId}/sync-codes`, (route) => {
    counters.syncs += 1;
    return route.fulfill({ status: 202, json: { id: "cmd-1", type: "SYNC_CODES", status: "PENDING", attempts: 0 } });
  });
  return counters;
}

async function openBox(page: Page, section: string) {
  await page.getByRole("button", { name: section }).click();
  await page.locator("summary", { hasText: "Cutia BC" }).click();
}

test("owner generates, lists, revokes and syncs backup codes and the pin is shown only once", async ({ page }) => {
  const messages: string[] = [];
  page.on("console", (message) => messages.push(message.text()));
  const counters = await mockKeyBox(page);

  await signInAsOwner(page);
  await page.waitForLoadState("networkidle");
  await openBox(page, "Dispozitive & mesaje");

  await expect(page.getByRole("heading", { name: "Coduri de rezervă (mod degradat)" })).toBeVisible();
  await expect(page.getByText("Nu există coduri de rezervă.")).toBeVisible();

  await page.getByLabel(/Etichetă/).fill("ușa din spate");
  await page.getByRole("button", { name: "Generează codul" }).click();
  await expect(page.getByTestId("backup-pin")).toHaveText(pin);
  await expect(page.getByTestId("backup-code-code-1")).toContainText("ușa din spate");
  await expect(page.getByTestId("backup-code-code-1")).toContainText("Neconfirmat de cutie");
  await expect(page.getByTestId("backup-sync-state")).toContainText("1 cod(uri) active nu au fost încă confirmate");
  expect(counters.creates).toBe(1);

  const stored = await page.evaluate(() => JSON.stringify([{ ...localStorage }, { ...sessionStorage }, document.cookie]));
  expect(stored).not.toContain(pin);
  expect(messages.join("\n")).not.toContain(pin);

  await page.getByRole("button", { name: "Ascunde PIN-ul" }).click();
  await expect(page.getByTestId("backup-pin")).toHaveCount(0);

  await page.getByRole("button", { name: "Sincronizează acum" }).click();
  await expect(page.getByText("Sincronizarea a fost pusă în coadă")).toBeVisible();
  expect(counters.syncs).toBe(1);

  await page.getByRole("button", { name: "Revocă codul" }).click();
  expect(counters.revokes).toBe(0);
  await page.getByRole("button", { name: "Confirmă revocarea codului" }).click();
  await expect(page.getByTestId("backup-code-code-1")).toContainText("Revocat");
  expect(counters.revokes).toBe(1);

  //the pin lives only in the component state
  await page.reload();
  await openBox(page, "Dispozitive & mesaje");
  await expect(page.getByTestId("backup-code-code-1")).toContainText("Revocat");
  await expect(page.locator("body")).not.toContainText(pin);
});

test("owner confirms an offline use of a backup code", async ({ page }) => {
  const used: StoredCode = { id: "code-used", slotNumber: 1, kind: "BACKUP", label: "garaj", status: "USED", needsReview: true, synced: true,
    validFrom: "2027-06-01T10:00:00Z", validUntil: "2099-01-01T00:00:00Z", usedAt: "2027-06-10T12:00:00Z", createdAt: "2027-06-01T10:00:00Z" };
  const counters = await mockKeyBox(page, [used]);

  await signInAsOwner(page);
  await page.waitForLoadState("networkidle");
  await openBox(page, "Dispozitive & mesaje");

  await expect(page.getByTestId("backup-code-code-used")).toContainText("De verificat");
  await page.getByRole("button", { name: "Confirmă folosirea" }).click();
  await expect(page.getByTestId("backup-code-code-used")).not.toContainText("De verificat");
  expect(counters.reviews).toBe(1);
});

test("the backup codes panel is in English when the language cookie says so", async ({ page, context }) => {
  await context.addCookies([{ name: "lang", value: "en", url: "http://127.0.0.1:3000" }]);
  await mockKeyBox(page);

  await page.goto("/login");
  await page.getByLabel("Email").fill(ownerEmail);
  await page.getByLabel("Password").fill(ownerPassword);
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page).toHaveURL(/\/owner$/, { timeout: 30_000 });
  await expect(page.getByRole("heading", { name: "Pensiunea Codru" })).toBeVisible();
  await page.waitForLoadState("networkidle");
  await openBox(page, "Devices & messages");

  await expect(page.getByRole("heading", { name: "Backup codes (degraded mode)" })).toBeVisible();
  await expect(page.getByText("There are no backup codes.")).toBeVisible();
  await page.getByRole("button", { name: "Generate the code" }).click();
  await expect(page.getByText(/The PIN is shown only once/)).toBeVisible();
  await expect(page.getByRole("button", { name: "Sync now" })).toBeVisible();
  await page.getByRole("button", { name: "Revoke the code" }).click();
  await expect(page.getByRole("alertdialog", { name: "Confirm revoking the code" })).toBeVisible();
});
