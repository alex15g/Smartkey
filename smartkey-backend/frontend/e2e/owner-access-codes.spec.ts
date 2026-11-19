import { expect, test } from "@playwright/test";
import { signInAsOwner } from "./session-helpers";

const cabinId = "8bb06f87-4021-49e5-a7c7-7ed2e83bd52d";
const reservationId = "res-e2e-pin";
const day = 86400000;
const reservation = {
  id: reservationId, cabinId, guestName: "Oaspete PIN", guestEmail: "oaspete@example.test", guestCount: 2,
  checkIn: new Date(Date.now() - day).toISOString(), checkOut: new Date(Date.now() + 2 * day).toISOString(),
  status: "CONFIRMED", source: "MANUAL", totalPrice: 200, currency: "EUR", paymentStatus: "UNPAID",
};
const none = { issued: false, validPair: false, issuedAt: null, arrival: "NONE", departure: "NONE",
  arrivalFrom: null, arrivalUntil: null, departureFrom: null, departureUntil: null };
const active = { issued: true, validPair: true, issuedAt: new Date().toISOString(), arrival: "ACTIVE", departure: "ACTIVE",
  arrivalFrom: reservation.checkIn, arrivalUntil: reservation.checkOut, departureFrom: reservation.checkIn, departureUntil: reservation.checkOut };

test("owner issues and reissues pins from the reservation detail without caching them", async ({ page }) => {
  let issuedCount = 0;
  let state: object = none;
  await page.route((url) => url.pathname === "/api/reservations", (route) => route.fulfill({ json: [reservation] }));
  await page.route((url) => url.pathname === "/api/ical/events", (route) => route.fulfill({ json: [] }));
  await page.route(`**/api/reservations/${reservationId}/payments`, (route) => route.fulfill({ json: [] }));
  await page.route(`**/api/reservations/${reservationId}/access-code`, async (route) => {
    if (route.request().method() === "POST") {
      issuedCount += 1;
      state = active;
      return route.fulfill({ status: 201, json: { reservationId, arrivalCode: `10000${issuedCount}`, departureCode: `20000${issuedCount}`,
        arrivalFrom: reservation.checkIn, arrivalUntil: reservation.checkOut, departureFrom: reservation.checkIn, departureUntil: reservation.checkOut } });
    }
    return route.fulfill({ json: state });
  });

  await signInAsOwner(page);
  await page.getByRole("button", { name: "Calendar & rezervări" }).click();
  await page.locator("summary", { hasText: "Oaspete PIN" }).click();
  await expect(page.getByText("Nu există PIN-uri active")).toBeVisible();

  await page.getByRole("button", { name: "Emite PIN-uri" }).click();
  await expect(page.getByTestId("arrival-pin")).toHaveText("100001");
  await expect(page.getByTestId("access-code-state")).toContainText("Există o pereche de PIN-uri validă");

  await page.getByRole("button", { name: "Reemite PIN-uri" }).click();
  await expect(page.getByRole("alertdialog")).toContainText("oaspetelui prin email");
  expect(issuedCount).toBe(1);
  await page.getByRole("button", { name: "Confirmă reemiterea" }).click();
  await expect(page.getByTestId("arrival-pin")).toHaveText("100002");
  expect(issuedCount).toBe(2);

  //the pins live only in the component state
  const stored = await page.evaluate(() => JSON.stringify([{ ...localStorage }, { ...sessionStorage }, document.cookie]));
  expect(stored).not.toContain("100002");
  expect(stored).not.toContain("200002");

  await page.reload();
  await page.getByRole("button", { name: "Calendar & rezervări" }).click();
  await page.locator("summary", { hasText: "Oaspete PIN" }).click();
  await expect(page.getByText("Există o pereche de PIN-uri validă")).toBeVisible();
  await expect(page.getByTestId("arrival-pin")).toHaveCount(0);
  await expect(page.locator("body")).not.toContainText("100002");
});
