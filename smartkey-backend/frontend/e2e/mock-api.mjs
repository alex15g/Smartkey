import { createServer } from "node:http";

const cabinId = "8bb06f87-4021-49e5-a7c7-7ed2e83bd52d";
const property = { slug: "pensiunea-codru", name: "Pensiunea Codru", description: "O proprietate de test izolată.",
  location: "Brașov", publicEmail: "gazda@example.test", publicPhone: null, checkInTime: "15:00:00",
  checkOutTime: "11:00:00", timezone: "Europe/Bucharest", currency: "EUR", termsVersion: "terms-1",
  termsText: "Termeni e2e.", cancellationPolicyVersion: "cancel-1", cancellationPolicy: "Anulare până la termen.",
  guestCancellationEnabled: true, cancellationDeadlineHours: 24,
  paymentMethods: [{ method: "CASH", instructions: "Numerar la sosire" }],
  featuredCabins: [{ id: cabinId, name: "Cabana Test", description: "Cabana E2E", capacity: 4, imageUrl: null }] };
const cabin = { id: cabinId, propertySlug: property.slug, propertyName: property.name, location: property.location,
  name: "Cabana Test", description: "Cabana E2E cu date izolate.", capacity: 4, facilities: ["Wi-Fi", "Saună"],
  houseRules: "Fără fumat.", timezone: property.timezone, currency: "EUR", checkInTime: "15:00:00",
  checkOutTime: "11:00:00", photos: [], startingPricePerNight: 180, startingPriceCurrency: "RON" };
const guestStayRequests = [];
const send = (response, status, body) => { response.writeHead(status, { "Content-Type": "application/json" }); response.end(JSON.stringify(body)); };
//test-only owner account of the mock backend
const ownerAccount = { email: "owner-e2e@example.test", password: "e2e-only-owner-password" };
//sessions mirror the backend auth contract: rotating refresh tokens, revocation on logout
const activeRefreshTokens = new Set();
const activeAccessTokens = new Set();
let tokenSequence = 0;
function issueSession() {
  tokenSequence += 1;
  const accessToken = `header.${Buffer.from(JSON.stringify({ role: "OWNER", n: tokenSequence })).toString("base64url")}.signature`;
  const refreshToken = `e2e-refresh-${tokenSequence}`;
  activeAccessTokens.add(accessToken);
  activeRefreshTokens.add(refreshToken);
  return { accessToken, refreshToken, tokenType: "Bearer", expiresInSeconds: 900 };
}
async function readJson(request) {
  const chunks = [];
  for await (const chunk of request) chunks.push(chunk);
  try {
    return JSON.parse(Buffer.concat(chunks).toString("utf8") || "{}");
  } catch {
    return {};
  }
}
function isPublicPath(url, method) {
  return url.pathname === "/ready" || url.pathname.startsWith("/__test/") || url.pathname.startsWith("/api/public/")
    || url.pathname.startsWith("/api/auth/") || (url.pathname === "/api/reservations" && method === "POST");
}
function hasValidAccessToken(request) {
  const header = request.headers.authorization ?? "";
  return header.startsWith("Bearer ") && activeAccessTokens.has(header.slice("Bearer ".length));
}
const notification = { id: "notification-e2e", category: "DEVICE_TAMPER", title: "Alertă dispozitiv: TAMPER",
  body: "Dispozitivul box-e2e a raportat evenimentul TAMPER.", entityType: "KEY_BOX", entityId: "box-e2e",
  createdAt: "2027-06-01T10:00:00Z", readAt: null, emailStatus: "PENDING" };

createServer(async (request, response) => {
  const url = new URL(request.url, "http://localhost");
  if (url.pathname === "/ready") return send(response, 200, { ready: true });
  //test control: simulate the expiry of every issued access token
  if (url.pathname === "/__test/expire-access-tokens" && request.method === "POST") {
    activeAccessTokens.clear();
    response.writeHead(204);
    return response.end();
  }
  if (url.pathname === "/api/auth/login" && request.method === "POST") {
    const body = await readJson(request);
    if (body.email !== ownerAccount.email || body.password !== ownerAccount.password) {
      return send(response, 401, { detail: "Invalid email or password" });
    }
    return send(response, 200, issueSession());
  }
  if (url.pathname === "/api/auth/refresh" && request.method === "POST") {
    const body = await readJson(request);
    if (typeof body.refreshToken !== "string" || !body.refreshToken.trim()) {
      return send(response, 400, { detail: "refreshToken must not be blank" });
    }
    if (!activeRefreshTokens.delete(body.refreshToken)) return send(response, 401, { detail: "Invalid refresh token" });
    return send(response, 200, issueSession());
  }
  if (url.pathname === "/api/auth/logout" && request.method === "POST") {
    const body = await readJson(request);
    if (typeof body.refreshToken !== "string" || !body.refreshToken.trim()) {
      return send(response, 400, { detail: "refreshToken must not be blank" });
    }
    activeRefreshTokens.delete(body.refreshToken);
    response.writeHead(204);
    return response.end();
  }
  if (!isPublicPath(url, request.method) && !hasValidAccessToken(request)) {
    return send(response, 401, { detail: "Authentication required" });
  }
  if (url.pathname === "/api/cabins" && request.method === "GET") return send(response, 200, [cabin]);
  if (url.pathname === "/api/properties/me/public-profile") return send(response, 200, { ...property, publicVisible: true,
    publicEmail: property.publicEmail, publicPhone: "", featuredCabins: undefined });
  if (url.pathname === "/api/key-boxes") return send(response, 200, []);
  if (url.pathname === "/api/staff-cards") return send(response, 200, []);
  if (url.pathname === "/api/message-templates" || url.pathname === "/api/messages") return send(response, 200, []);
  if (url.pathname === "/api/owner/dashboard") return send(response, 200, { counts: {}, upcoming: [], activeCabins: 1, cabinStates: [], alerts: [] });
  if (url.pathname === "/api/reports/summary") return send(response, 200, { byCurrency: [], statuses: [], bySource: [], byCabin: [], monthly: [] });
  if (url.pathname === `/api/reservations` && request.method === "GET") return send(response, 200, []);
  if (url.pathname === `/api/cabins/${cabinId}/images` && request.method === "POST") {
    let receivedBytes = 0;
    for await (const chunk of request) receivedBytes += chunk.length;
    return send(response, 201, { receivedBytes, contentType: request.headers["content-type"] ?? "" });
  }
  if (url.pathname === `/api/cabins/${cabinId}/images`) return send(response, 200, []);
  if (url.pathname === `/api/cabins/${cabinId}/pricing`) return send(response, 200, {});
  if (url.pathname === `/api/cabins/${cabinId}/seasons`) return send(response, 200, []);
  if (url.pathname === "/api/owner/notifications" && request.method === "GET") {
    return send(response, 200, { items: [notification], unreadCount: notification.readAt ? 0 : 1 });
  }
  if (url.pathname === `/api/owner/notifications/${notification.id}/read` && request.method === "PATCH") {
    notification.readAt = "2027-06-01T11:00:00Z";
    response.writeHead(204);
    return response.end();
  }
  if (url.pathname === "/api/public/properties") return send(response, 200, [{ slug: "pensiunea-codru", updatedAt: "2026-11-19T10:00:00Z" }]);
  if (url.pathname === "/api/public/properties/pensiunea-codru") return send(response, 200, property);
  if (url.pathname === "/api/public/properties/pensiunea-codru/cabins") return send(response, 200, [cabin]);
  if (url.pathname === `/api/public/properties/pensiunea-codru/cabins/${cabinId}`) return send(response, 200, cabin);
  if (url.pathname.endsWith(`/cabins/${cabinId}/availability`)) return send(response, 200, {
    cabinId, timezone: cabin.timezone, from: url.searchParams.get("from"), to: url.searchParams.get("to"),
    //days 20 and 21 of the requested month are booked
    unavailablePeriods: [{ checkIn: `${url.searchParams.get("from").slice(0, 8)}20`, checkOut: `${url.searchParams.get("from").slice(0, 8)}22` }],
  });
  if (url.pathname.endsWith("/search")) return send(response, 200, [cabin]);
  if (url.pathname === `/api/public/cabins/${cabinId}/quote`) return send(response, 200, {
    currency: "EUR", nights: 2, nightly: [], accommodation: 180, longStayDiscount: 0,
    extraGuests: 0, cleaningFee: 20, total: 200,
  });
  if (url.pathname === "/api/reservations" && request.method === "POST") {
    const key = request.headers["idempotency-key"];
    if (!key) return send(response, 400, { detail: "idempotency key is required" });
    return send(response, 201, { id: "e2e-reservation", status: "PENDING", guestReservationUrl: "http://127.0.0.1:3000/reservations/e2e-token" });
  }
  if (url.pathname === "/api/public/reservations/e2e-token/stay-time-requests" && request.method === "POST") {
    const body = await readJson(request);
    if (body.time === "23:00") return send(response, 422, { detail: "the requested time is too far from the standard time" });
    guestStayRequests.push({ kind: body.kind, status: "PENDING", requestedAt: "2027-06-03T10:00:00Z", decisionReason: null });
    return send(response, 201, guestStayRequests[guestStayRequests.length - 1]);
  }
  if (url.pathname === "/api/public/reservations/e2e-token") return send(response, 200, {
    guestName: "Guest E2E", status: "CONFIRMED", propertyName: property.name, location: property.location,
    cabinName: cabin.name, checkIn: "2027-06-01T12:00:00Z", checkOut: "2027-06-03T08:00:00Z", guestCount: 2,
    paymentMethod: "CASH", paymentInstructions: "Numerar la sosire", paymentStatus: "NOT_RECORDED",
    cancellationPolicyVersion: "cancel-1", cancellationPolicy: property.cancellationPolicy,
    cancellationAllowed: true, standardCheckInTime: "15:00:00", timezone: property.timezone,
    arrivalInstructions: "Detaliile de acces sunt trimise separat.",
    earlyCheckInRequestAllowed: true, lateCheckOutRequestAllowed: !guestStayRequests.some((item) => item.kind === "LATE_CHECK_OUT"),
    stayTimeRequests: guestStayRequests,
    totalPrice: 600, amountPaid: 200, amountDue: 400, priceCurrency: "RON",
  });
  if (url.pathname === "/api/public/reservations/e2e-token/cancel" && request.method === "POST") return send(response, 204, {});
  return send(response, 404, { detail: "not found" });
}).listen(8081, "127.0.0.1");
