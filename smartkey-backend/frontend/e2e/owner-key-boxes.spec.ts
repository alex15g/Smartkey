import { expect, test } from "@playwright/test";
import { signInAsOwner } from "./session-helpers";

const cabinId = "8bb06f87-4021-49e5-a7c7-7ed2e83bd52d";
const boxId = "b-e2e-1";
const password = "E2e-Only-Secret-Pw";

test("owner registers a box, assigns a slot and manages mqtt credentials without caching the password", async ({ page }) => {
  const messages: string[] = [];
  page.on("console", (message) => messages.push(message.text()));
  let listLoads = 0;
  let box: Record<string, unknown> | null = null;
  let credential = { username: "box-e2e", status: "PENDING", version: 0, issuedAt: null as string | null, revokedAt: null as string | null, lastError: null };
  let issueCount = 0;
  let revokeCount = 0;
  const boxView = () => ({ ...box, mqttCredentials: null });

  await page.route((url) => url.pathname === "/api/key-boxes", async (route) => {
    if (route.request().method() === "POST") {
      const body = route.request().postDataJSON() as { deviceId: string; name: string };
      box = { id: boxId, deviceId: body.deviceId, name: body.name, online: false, lastSeenAt: null, mode: "ONLINE", firmwareVersion: null, slots: [] };
      return route.fulfill({ status: 201, json: boxView() });
    }
    listLoads += 1;
    return route.fulfill({ json: box ? [boxView()] : [] });
  });
  await page.route(`**/api/key-boxes/${boxId}/slots`, (route) => {
    box = { ...box, slots: [{ slotNumber: 1, cabinId, keyState: "IN_BOX", doorState: "CLOSED" }] };
    return route.fulfill({ status: 201, json: boxView() });
  });
  await page.route(`**/api/key-boxes/${boxId}/mqtt-credentials`, (route) => {
    const method = route.request().method();
    if (method === "POST") {
      issueCount += 1;
      credential = { ...credential, status: "ACTIVE", version: issueCount, issuedAt: new Date().toISOString(), revokedAt: null };
      return route.fulfill({ json: { username: "box-e2e", password, version: issueCount }, headers: { "Cache-Control": "no-store" } });
    }
    if (method === "DELETE") {
      revokeCount += 1;
      credential = { ...credential, status: "REVOKED", revokedAt: new Date().toISOString() };
      return route.fulfill({ status: 204 });
    }
    return route.fulfill({ json: credential });
  });

  await signInAsOwner(page);
  //the page loads its data twice after sign-in, a late answer would overwrite the registered box
  await expect.poll(() => listLoads).toBeGreaterThanOrEqual(2);
  await page.waitForLoadState("networkidle");
  await page.getByRole("button", { name: "Dispozitive & mesaje" }).click();

  await page.getByLabel("Device ID").fill("box-e2e");
  await page.getByLabel("Nume cutie").fill("Cutia E2E");
  await page.getByRole("button", { name: "Înregistrează cutia" }).click();
  await page.locator("summary", { hasText: "Cutia E2E" }).click();
  await expect(page.getByTestId("credential-status")).toContainText("Stare: În așteptare");

  await page.getByRole("button", { name: "Atribuie slotul" }).click();
  await expect(page.getByTestId("slot-1")).toContainText("Cabana Test");

  await page.getByRole("button", { name: "Emite credențiale" }).click();
  await expect(page.getByTestId("mqtt-password")).toHaveText(password);
  await expect(page.getByTestId("credential-status")).toContainText("Stare: Activ");

  const stored = await page.evaluate(() => JSON.stringify([{ ...localStorage }, { ...sessionStorage }, document.cookie]));
  expect(stored).not.toContain(password);
  expect(messages.join("\n")).not.toContain(password);

  await page.getByRole("button", { name: "Ascunde parola" }).click();
  await expect(page.getByTestId("mqtt-password")).toHaveCount(0);

  await page.getByRole("button", { name: "Rotește credențialele" }).click();
  await expect(page.getByRole("alertdialog")).toContainText("Parola veche nu mai funcționează");
  expect(issueCount).toBe(1);
  await page.getByRole("button", { name: "Confirmă rotirea" }).click();
  await expect(page.getByTestId("mqtt-password")).toHaveText(password);
  expect(issueCount).toBe(2);

  await page.getByRole("button", { name: "Revocă credențialele" }).click();
  expect(revokeCount).toBe(0);
  await page.getByRole("button", { name: "Confirmă revocarea" }).click();
  await expect(page.getByTestId("credential-status")).toContainText("Stare: Revocat");
  await expect(page.getByTestId("mqtt-password")).toHaveCount(0);
  expect(revokeCount).toBe(1);

  //the password lives only in the component state
  await page.reload();
  await page.getByRole("button", { name: "Dispozitive & mesaje" }).click();
  await page.locator("summary", { hasText: "Cutia E2E" }).click();
  await expect(page.getByTestId("credential-status")).toContainText("Stare: Revocat");
  await expect(page.locator("body")).not.toContainText(password);
});
