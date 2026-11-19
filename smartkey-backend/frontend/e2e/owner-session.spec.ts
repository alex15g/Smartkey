import { expect, test } from "@playwright/test";
import { mockApiUrl, refreshCookie, refreshCookieName, signInAsOwner } from "./session-helpers";

test("login keeps the refresh token only in an HttpOnly cookie", async ({ page }) => {
  const loginResponse = await signInAsOwner(page);

  const body = await loginResponse.json() as Record<string, unknown>;
  expect(typeof body.accessToken).toBe("string");
  expect(body).not.toHaveProperty("refreshToken");

  const cookie = await refreshCookie(page);
  expect(cookie).toBeDefined();
  expect(cookie?.httpOnly).toBe(true);
  expect(cookie?.sameSite).toBe("Lax");
  expect(cookie?.path).toBe("/api/auth");
  expect(await page.evaluate(() => document.cookie)).not.toContain(refreshCookieName);
});

test("reload keeps the owner session", async ({ page }) => {
  await signInAsOwner(page);
  await page.reload();
  await expect(page.getByRole("heading", { name: "Pensiunea Codru" })).toBeVisible();
  await expect(page).toHaveURL(/\/owner$/);
});

test("an expired access token is refreshed and the request is retried", async ({ page, request }) => {
  await signInAsOwner(page);
  const before = await refreshCookie(page);
  expect((await request.post(`${mockApiUrl}/__test/expire-access-tokens`)).status()).toBe(204);

  const refreshResponse = page.waitForResponse((response) => response.url().endsWith("/api/auth/refresh"));
  await page.getByRole("button", { name: "Notificări" }).click();
  expect((await refreshResponse).status()).toBe(200);
  await expect(page.getByRole("heading", { name: "Alertă dispozitiv: TAMPER" })).toBeVisible();

  const after = await refreshCookie(page);
  expect(after?.value).toBeTruthy();
  expect(after?.value).not.toBe(before?.value);

  //the rotated-out token cannot be used again
  const reuse = await request.post(`${mockApiUrl}/api/auth/refresh`, { data: { refreshToken: before?.value } });
  expect(reuse.status()).toBe(401);
});

test("an upload close to the 5 MB limit passes through the route handler", async ({ page }) => {
  const loginResponse = await signInAsOwner(page);
  const { accessToken } = await loginResponse.json() as { accessToken: string };
  const size = 5 * 1024 * 1024 - 64 * 1024;
  const upload = await page.request.post("/api/cabins/8bb06f87-4021-49e5-a7c7-7ed2e83bd52d/images", {
    headers: { Authorization: `Bearer ${accessToken}` },
    multipart: { file: { name: "large.jpg", mimeType: "image/jpeg", buffer: Buffer.alloc(size, 1) } },
  });
  expect(upload.status()).toBe(201);
  const body = await upload.json() as { receivedBytes: number; contentType: string };
  expect(body.contentType).toMatch(/^multipart\/form-data; boundary=/);
  expect(body.receivedBytes).toBeGreaterThan(size);
});

test("logout revokes the refresh token and clears the cookie", async ({ page, request }) => {
  await signInAsOwner(page);
  const revoked = await refreshCookie(page);
  expect(revoked).toBeDefined();

  await page.getByRole("button", { name: "Deconectare" }).click();
  await expect(page).toHaveURL(/\/login$/);
  expect(await refreshCookie(page)).toBeUndefined();

  //the backend no longer accepts the token
  const direct = await request.post(`${mockApiUrl}/api/auth/refresh`, { data: { refreshToken: revoked?.value } });
  expect(direct.status()).toBe(401);

  //replaying the revoked cookie through the frontend is refused too
  await page.context().addCookies([{ ...revoked!, expires: -1 }]);
  const replay = await page.request.post("/api/auth/refresh");
  expect(replay.status()).toBe(401);
  expect(await replay.json()).not.toHaveProperty("accessToken");
});

test("refresh without the session cookie returns 401", async ({ request }) => {
  const response = await request.post("/api/auth/refresh", { data: {} });
  expect(response.status()).toBe(401);
});

test("cross-origin state-changing requests are rejected", async ({ request }) => {
  const login = await request.post("/api/auth/login", {
    headers: { Origin: "https://attacker.example" },
    data: { email: "owner-e2e@example.test", password: "wrong-password" },
  });
  expect(login.status()).toBe(403);

  const refresh = await request.post("/api/auth/refresh", { headers: { Origin: "https://attacker.example" }, data: {} });
  expect(refresh.status()).toBe(403);
});
