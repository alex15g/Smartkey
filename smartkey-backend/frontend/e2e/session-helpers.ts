import { expect, type Page } from "@playwright/test";

//test-only credentials of the owner account in e2e/mock-api.mjs
export const ownerEmail = "owner-e2e@example.test";
export const ownerPassword = "e2e-only-owner-password";
export const refreshCookieName = "smartkey_refresh";
export const mockApiUrl = "http://127.0.0.1:8081";

export async function signInAsOwner(page: Page) {
  await page.goto("/login");
  await page.getByLabel("Email").fill(ownerEmail);
  await page.getByLabel("Parola").fill(ownerPassword);
  const loginResponse = page.waitForResponse((response) => response.url().endsWith("/api/auth/login"));
  await page.getByRole("button", { name: "Autentificare" }).click();
  const response = await loginResponse;
  //the first visit compiles the owner page in the dev server, which can take longer than the default 5 seconds
  await expect(page).toHaveURL(/\/owner$/, { timeout: 30_000 });
  await expect(page.getByRole("heading", { name: "Pensiunea Codru" })).toBeVisible();
  return response;
}

export async function refreshCookie(page: Page) {
  const cookies = await page.context().cookies();
  return cookies.find((cookie) => cookie.name === refreshCookieName);
}
