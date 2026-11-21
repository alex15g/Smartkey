import { expect, test, type Page } from "@playwright/test";
import { ownerEmail, ownerPassword, signInAsOwner } from "./session-helpers";

const cabinId = "8bb06f87-4021-49e5-a7c7-7ed2e83bd52d";
//test only value, a made up card uid
const uid = "9F8E7D6C";

type StoredCard = {
  id: string; label: string; cabinIds: string[]; status: string; createdAt: string; revokedAt: string | null; lastUsedAt: string | null;
};

//the mock api answers only part of the endpoints, the team and staff card routes are answered here
async function mockStaffCards(page: Page, initial: StoredCard[] = []) {
  let cards = initial;
  const seen = { creates: [] as { label: string; uid: string; cabinIds: string[] }[], updates: 0, revokes: 0 };
  await page.route((url) => url.pathname === "/api/owner/team", (route) => route.fulfill({ json: { grants: [], invitations: [] } }));
  await page.route((url) => url.pathname === "/api/staff-cards", (route) => {
    if (route.request().method() === "POST") {
      const body = route.request().postDataJSON() as { label: string; uid: string; cabinIds: string[] };
      seen.creates.push(body);
      const created: StoredCard = { id: `card-${seen.creates.length}`, label: body.label, cabinIds: body.cabinIds, status: "ACTIVE",
        createdAt: new Date().toISOString(), revokedAt: null, lastUsedAt: null };
      cards = [created, ...cards];
      return route.fulfill({ status: 201, headers: { "Cache-Control": "no-store" }, json: created });
    }
    return route.fulfill({ json: cards });
  });
  await page.route(/\/api\/staff-cards\/[^/]+$/, (route) => {
    const id = route.request().url().split("/").pop();
    if (route.request().method() === "PATCH") {
      seen.updates += 1;
      const body = route.request().postDataJSON() as { label: string; cabinIds: string[] };
      cards = cards.map((item) => item.id === id ? { ...item, label: body.label, cabinIds: body.cabinIds } : item);
      return route.fulfill({ json: cards.find((item) => item.id === id) });
    }
    seen.revokes += 1;
    cards = cards.map((item) => item.id === id ? { ...item, status: "REVOKED", revokedAt: new Date().toISOString() } : item);
    return route.fulfill({ status: 204 });
  });
  return seen;
}

test("owner registers, edits and revokes a staff card and the uid is never kept", async ({ page }) => {
  const messages: string[] = [];
  page.on("console", (message) => messages.push(message.text()));
  const seen = await mockStaffCards(page);

  await signInAsOwner(page);
  await page.waitForLoadState("networkidle");
  await page.getByRole("navigation", { name: "Meniu proprietar" }).getByRole("button", { name: "Echipă" }).click();

  await expect(page.getByRole("heading", { name: "Carduri RFID pentru personal" })).toBeVisible();
  await expect(page.getByText("Nu există carduri RFID înregistrate.")).toBeVisible();

  //an invalid uid is stopped in the browser
  await page.getByLabel(/Etichetă/).fill("Maria, curățenie");
  await page.getByLabel(/UID-ul cardului/).fill("04A1B2");
  await page.getByLabel("Cabana Test").check();
  await page.getByRole("button", { name: "Înregistrează cardul" }).click();
  await expect(page.getByText(/UID invalid/)).toBeVisible();
  expect(seen.creates).toHaveLength(0);

  await page.getByLabel(/UID-ul cardului/).fill("9f:8e:7d:6c");
  await page.getByRole("button", { name: "Înregistrează cardul" }).click();
  await expect(page.getByTestId("staff-card-card-1")).toContainText("Maria, curățenie");
  await expect(page.getByTestId("staff-card-card-1")).toContainText("Cabane: Cabana Test");
  await expect(page.getByTestId("staff-card-card-1")).toContainText("Nefolosit încă");
  expect(seen.creates).toEqual([{ label: "Maria, curățenie", uid, cabinIds: [cabinId] }]);
  await expect(page.getByLabel(/UID-ul cardului/)).toHaveValue("");

  const stored = await page.evaluate(() => JSON.stringify([{ ...localStorage }, { ...sessionStorage }, document.cookie]));
  expect(stored).not.toContain(uid);
  expect(messages.join("\n")).not.toContain(uid);

  await page.getByRole("button", { name: "Modifică cardul Maria, curățenie" }).click();
  await page.locator("#staff-card-edit-label-card-1").fill("Maria nou");
  await page.getByRole("button", { name: "Salvează" }).click();
  await expect(page.getByTestId("staff-card-card-1")).toContainText("Maria nou");
  expect(seen.updates).toBe(1);

  await page.getByRole("button", { name: "Revocă cardul" }).click();
  expect(seen.revokes).toBe(0);
  await page.getByRole("button", { name: "Confirmă revocarea cardului" }).click();
  await expect(page.getByTestId("staff-card-card-1")).toContainText("Revocat");
  await expect(page.getByTestId("staff-card-card-1").getByRole("button")).toHaveCount(0);
  expect(seen.revokes).toBe(1);

  //the uid exists only in the form until the card is registered
  await page.reload();
  await page.getByRole("navigation", { name: "Meniu proprietar" }).getByRole("button", { name: "Echipă" }).click();
  await expect(page.getByTestId("staff-card-card-1")).toContainText("Revocat");
  await expect(page.locator("body")).not.toContainText(uid);
});

test("the staff card panel is in English when the language cookie says so", async ({ page, context }) => {
  await context.addCookies([{ name: "lang", value: "en", url: "http://127.0.0.1:3000" }]);
  const seen = await mockStaffCards(page, [{ id: "card-old", label: "Ion", cabinIds: [cabinId], status: "ACTIVE",
    createdAt: "2027-06-01T10:00:00Z", revokedAt: null, lastUsedAt: "2027-06-10T12:00:00Z" }]);

  await page.goto("/login");
  await page.getByLabel("Email").fill(ownerEmail);
  await page.getByLabel("Password").fill(ownerPassword);
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page).toHaveURL(/\/owner$/, { timeout: 30_000 });
  await expect(page.getByRole("heading", { name: "Pensiunea Codru" })).toBeVisible();
  await page.waitForLoadState("networkidle");
  await page.getByRole("navigation", { name: "Owner menu" }).getByRole("button", { name: "Team" }).click();

  await expect(page.getByRole("heading", { name: "Staff RFID cards" })).toBeVisible();
  await expect(page.getByTestId("staff-card-card-old")).toContainText("Last used at");
  await expect(page.getByRole("button", { name: "Register the card" })).toBeDisabled();
  await page.getByRole("button", { name: "Revoke the card" }).click();
  await expect(page.getByRole("alertdialog", { name: "Confirm revoking the card" })).toBeVisible();
  expect(seen.revokes).toBe(0);
});
