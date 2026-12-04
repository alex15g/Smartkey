//screenshots for the documentation (docs/images/screenshots), taken from a running backend with demo data
//usage, from smartkey-backend/frontend, see docs/images/README.md "Regenerating the screenshots":
//  node scripts/capture-screenshots.mjs all       seed and capture with one simulator session (recommended)
//  node scripts/capture-screenshots.mjs seed      adds demo data through the api (fresh test stack only)
//  node scripts/capture-screenshots.mjs capture   takes the screenshots with playwright
//  a second argument saves only some screenshots, for example: all 12,13,15
//settings come from environment variables, nothing secret is printed:
//  SMARTKEY_CAPTURE_API       backend url, default http://127.0.0.1:8090 (test stack)
//  SMARTKEY_CAPTURE_SITE      frontend url, default http://127.0.0.1:3000
//  SMARTKEY_CAPTURE_EMAIL     demo owner email, default demo@smartkey.local
//  SMARTKEY_CAPTURE_PASSWORD  demo owner password (required)
//  SMARTKEY_CAPTURE_BROKER    broker for the key box simulator, default tcp://127.0.0.1:1884
//  SMARTKEY_CAPTURE_SIM_CP    file with the maven classpath of the backend, used to start the simulator (all and seed)
//the guest link and the demo staff password made by seed are kept in %LOCALAPPDATA%\smartkey-hil\capture-state.json

import { spawn } from "node:child_process";
import { mkdirSync, readFileSync, writeFileSync, existsSync } from "node:fs";
import { randomBytes } from "node:crypto";
import path from "node:path";
import { fileURLToPath } from "node:url";

const here = path.dirname(fileURLToPath(import.meta.url));
const backendDir = path.resolve(here, "..", "..");
const outputDir = path.join(backendDir, "docs", "images", "screenshots");
const demoImages = path.join(backendDir, "src", "main", "resources", "demo-images");
const stateDir = path.join(process.env.LOCALAPPDATA ?? path.join(backendDir, "target"), "smartkey-hil");
const statePath = path.join(stateDir, "capture-state.json");

const api = process.env.SMARTKEY_CAPTURE_API ?? "http://127.0.0.1:8090";
const site = process.env.SMARTKEY_CAPTURE_SITE ?? "http://127.0.0.1:3000";
const ownerEmail = process.env.SMARTKEY_CAPTURE_EMAIL ?? "demo@smartkey.local";
const ownerPassword = process.env.SMARTKEY_CAPTURE_PASSWORD;
const broker = process.env.SMARTKEY_CAPTURE_BROKER ?? "tcp://127.0.0.1:1884";

const ZONE = "Europe/Bucharest";
const DEVICE_ID = "demo-box-1";
const STAFF_EMAIL = "staff.demo@example.test";
const VIEWPORT = { width: 1440, height: 900 };
//optional list of screenshot numbers to save, for example 12,13,15; the others are skipped
const only = process.argv[3]?.split(",").map((value) => value.trim());

function fail(message) {
  console.error(message);
  process.exit(1);
}

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

//offset of the property time zone at a given moment, in minutes
function zoneOffsetMinutes(date) {
  const format = new Intl.DateTimeFormat("en-US", { timeZone: ZONE, hourCycle: "h23", year: "numeric",
    month: "2-digit", day: "2-digit", hour: "2-digit", minute: "2-digit", second: "2-digit" });
  const parts = Object.fromEntries(format.formatToParts(date).map((part) => [part.type, part.value]));
  const asUtc = Date.UTC(+parts.year, +parts.month - 1, +parts.day, +parts.hour, +parts.minute, +parts.second);
  return Math.round((asUtc - date.getTime()) / 60000);
}

function localToday() {
  const [year, month, day] = new Intl.DateTimeFormat("en-CA", { timeZone: ZONE }).format(new Date()).split("-");
  return { year: +year, month: +month, day: +day };
}

//an instant at a local hour, a number of days from today in the property time zone
function localInstant(dayOffset, hour) {
  const today = localToday();
  const guess = Date.UTC(today.year, today.month - 1, today.day + dayOffset, hour, 0, 0);
  return new Date(guess - zoneOffsetMinutes(new Date(guess)) * 60000).toISOString();
}

function localDate(dayOffset) {
  const today = localToday();
  return new Date(Date.UTC(today.year, today.month - 1, today.day + dayOffset)).toISOString().slice(0, 10);
}

async function call(method, url, token, body, extraHeaders = {}) {
  const headers = { ...extraHeaders };
  if (token) headers.Authorization = `Bearer ${token}`;
  let payload;
  if (body instanceof FormData) {
    payload = body;
  } else if (body !== undefined) {
    headers["Content-Type"] = "application/json";
    payload = JSON.stringify(body);
  }
  const response = await fetch(api + url, { method, headers, body: payload });
  const text = await response.text();
  if (!response.ok) {
    //only the status and the problem title, the body of an access code response is never printed
    let title = "";
    try { title = JSON.parse(text).detail ?? JSON.parse(text).title ?? ""; } catch { title = ""; }
    throw new Error(`${method} ${url} failed with ${response.status} ${title}`);
  }
  return text ? JSON.parse(text) : null;
}

async function login(email, password) {
  const result = await call("POST", "/api/auth/login", null, { email, password });
  return result.accessToken;
}

async function waitFor(description, check, timeoutMs = 60_000) {
  const end = Date.now() + timeoutMs;
  while (Date.now() < end) {
    if (await check()) return;
    await sleep(1000);
  }
  throw new Error(`timed out waiting for ${description}`);
}

//the java key box simulator from the backend, driven through its console
function startSimulator() {
  const classpathFile = process.env.SMARTKEY_CAPTURE_SIM_CP;
  if (!classpathFile || !existsSync(classpathFile)) fail("set SMARTKEY_CAPTURE_SIM_CP to the classpath file, see docs/images/README.md");
  const classpath = [path.join(backendDir, "target", "classes"), readFileSync(classpathFile, "utf8").trim()].join(path.delimiter);
  const child = spawn("java", ["-cp", classpath, "com.smartkey.simulator.KeyBoxSimulator", "--broker", broker,
    "--device", DEVICE_ID, "--slots", "2"], { stdio: ["pipe", "pipe", "pipe"] });
  //the simulator output can repeat a typed code, so it is never shown
  child.stdout.resume();
  child.stderr.resume();
  return {
    send(line) { child.stdin.write(`${line}\n`); },
    async stop() {
      child.stdin.write("quit\n");
      await sleep(2000);
      if (child.exitCode === null) child.kill();
    },
  };
}

async function uploadPhoto(token, cabinId, name) {
  const form = new FormData();
  form.append("file", new Blob([readFileSync(path.join(demoImages, name))], { type: "image/jpeg" }), name);
  await call("POST", `/api/cabins/${cabinId}/images`, token, form);
}

function pricing(base, weekend, minNights) {
  return { currency: "RON", baseNightPrice: base, weekendNightPrice: weekend, cleaningFee: 100, extraGuestFee: 50,
    includedGuests: 2, minNights, longStayNights: 7, longStayDiscountPercent: 10 };
}

function stay(cabinId, guestName, guestCount, fromDay, toDay) {
  const email = `${guestName.toLowerCase().replace(/\s+/g, ".")}@example.test`;
  return { cabinId, guestName, guestEmail: email, guestCount, checkIn: localInstant(fromDay, 15),
    checkOut: localInstant(toDay, 11) };
}

async function manualStay(token, request) {
  return call("POST", "/api/reservations/manual", token, request, { "Idempotency-Key": randomBytes(12).toString("hex") });
}

async function publicStay(slug, request, note) {
  return call("POST", `/api/public/properties/${slug}/reservations`, null, {
    ...request, propertySlug: slug, estimatedArrivalTime: "16:00", guestNotes: note, paymentMethod: "BANK_TRANSFER",
    termsVersion: "demo-v1", cancellationPolicyVersion: "demo-cancel-v1", termsAccepted: true,
    cancellationPolicyAccepted: true, privacyAccepted: true, extraIds: [],
  }, { "Idempotency-Key": randomBytes(12).toString("hex") });
}

async function statusOf(token, reservationId) {
  return (await call("GET", `/api/reservations/${reservationId}`, token)).status;
}

async function pay(token, reservationId, amount, method, dayOffset, note) {
  await call("POST", `/api/reservations/${reservationId}/payments`, token,
    { amount, method, receivedAt: localInstant(dayOffset, 10), note });
}

//returns the simulator still connected, the caller stops it
async function seed() {
  const token = await login(ownerEmail, ownerPassword);
  const property = await call("GET", "/api/properties/me/public-profile", token);
  const slug = property.slug;
  const cabins = await call("GET", "/api/cabins", token);
  if (cabins.length !== 1) fail("seed expects the fresh demo data (one cabin); start a new test stack first");
  const premium = cabins[0];

  //two more cabins with prices and photos
  const pine = await call("POST", "/api/cabins", token, { name: "Cabana Brad",
    description: "Cabană din lemn cu două camere, sobă și foișor în livadă.", capacity: 4,
    houseRules: "Fără fumat în interior. Animalele de companie doar cu acordul gazdei.",
    facilities: ["sobă", "foișor", "grătar", "parcare"], featured: true, instantBooking: false });
  const studio = await call("POST", "/api/cabins", token, { name: "Studio Mesteacăn",
    description: "Studio pentru două persoane, cu bucătărie mică și vedere spre pădure.", capacity: 2,
    houseRules: "Liniște după ora 22:00.", facilities: ["bucătărie", "Wi-Fi", "parcare"], featured: true,
    instantBooking: false });
  await call("PUT", `/api/cabins/${pine.id}/pricing`, token, pricing(380, 430, 2));
  await call("PUT", `/api/cabins/${studio.id}/pricing`, token, pricing(260, 300, 2));
  for (const name of ["cabin-terrace.jpg", "cabin-living-room.jpg", "cabin-kitchen.jpg"]) await uploadPhoto(token, pine.id, name);
  for (const name of ["cabin-bedroom.jpg", "cabin-mountain-view.jpg", "cabin-bathroom.jpg"]) await uploadPhoto(token, studio.id, name);
  //the cleaning task made at check-out copies this list, the staff portal shows it
  await call("PUT", `/api/cabins/${pine.id}/checklist`, token, { required: true, items: ["Change the bed linen",
    "Clean the bathroom", "Empty the stove ash", "Sweep the porch", "Leave the key in the box"] });
  console.log("cabins added");

  //a key box with one compartment for each of the first two cabins
  const box = await call("POST", "/api/key-boxes", token, { deviceId: DEVICE_ID, name: "Key box - main gate" });
  await call("POST", `/api/key-boxes/${box.id}/slots`, token, { slotNumber: 1, cabinId: premium.id });
  await call("POST", `/api/key-boxes/${box.id}/slots`, token, { slotNumber: 2, cabinId: pine.id });
  console.log("key box added");
  const simulator = startSimulator();
  try {
    await seedStays(token, slug, premium, pine, studio, box, simulator);
  } catch (error) {
    await simulator.stop();
    throw error;
  }
  return simulator;
}

async function seedStays(token, slug, premium, pine, studio, box, simulator) {
  //requests from the public site, one confirmed by the owner, and manual bookings
  const checkedIn = await manualStay(token, stay(premium.id, "Ioana Exemplu", 2, -1, 2));
  const checkedOut = await manualStay(token, stay(pine.id, "Radu Test", 3, -2, 1));
  const guestStay = await publicStay(slug, stay(pine.id, "Sofia Demo", 2, 2, 5), "We arrive by car, around 16:00.");
  await call("POST", `/api/reservations/${guestStay.id}/confirm`, token);
  await publicStay(slug, stay(studio.id, "Victor Exemplu", 2, 1, 3), "Is a baby cot available?");
  await publicStay(slug, stay(pine.id, "Maria Test", 4, 7, 10), "Two adults and two children.");
  const cancelled = await manualStay(token, stay(studio.id, "Irina Test", 2, 4, 7));
  await call("POST", `/api/reservations/${cancelled.id}/cancel`, token, { reason: "Guest changed travel plans" });
  await manualStay(token, stay(studio.id, "Dan Demo", 2, 8, 12));
  const family = await manualStay(token, stay(premium.id, "Paul Exemplu", 4, 4, 7));
  console.log("reservations added");

  //payments, deposit terms and expenses for the payment state and the reports
  const totalOf = async (id) => (await call("GET", `/api/reservations/${id}`, token)).totalPrice;
  await pay(token, checkedIn.id, await totalOf(checkedIn.id), "BANK_TRANSFER", -5, "Full payment");
  await pay(token, checkedOut.id, await totalOf(checkedOut.id), "CASH", -2, "Paid on arrival");
  await call("PUT", `/api/reservations/${guestStay.id}/payments/terms`, token,
    { depositAmount: 400, depositDueAt: localInstant(1, 12), balanceDueAt: localInstant(2, 12) });
  await pay(token, guestStay.id, 400, "BANK_TRANSFER", 0, "Deposit");
  await pay(token, family.id, 800, "REVOLUT", -1, "Deposit");
  await call("POST", "/api/expenses", token, { cabinId: premium.id, category: "Cleaning supplies",
    description: "Detergents and towels", amount: 240, currency: "RON", spentAt: localDate(-6) });
  await call("POST", "/api/expenses", token, { cabinId: pine.id, category: "Firewood",
    description: "Two cubic metres", amount: 650, currency: "RON", spentAt: localDate(-10) });
  await call("POST", "/api/expenses", token, { cabinId: premium.id, category: "Maintenance",
    description: "Boiler service", amount: 350, currency: "RON", spentAt: localDate(-3) });
  console.log("payments and expenses added");

  //the owner's own version of the arrival instructions
  await call("POST", "/api/message-templates", token, { type: "D3_ARRIVAL_INSTRUCTIONS",
    subjectTemplate: "Your arrival at {{cabinName}}",
    bodyTemplate: "<p>Hello {{guestName}},</p><p>We look forward to welcoming you on {{checkIn}}. Park next to the "
      + "gate; the key box is on the left of the entrance and the access codes arrive in a separate email.</p>"
      + "<p>{{checkInInstructions}}</p><p><a href=\"{{reservationLink}}\">Your reservation</a></p>" });
  console.log("message template added");

  //a staff member for the cleaning of the cabin that is checked out below
  const invite = await call("POST", "/api/owner/team/invitations", token,
    { email: STAFF_EMAIL, cabinId: pine.id, permission: "CLEANING" });
  const staffPassword = randomBytes(18).toString("base64url");
  const inviteToken = invite.path.split("/").pop();
  await call("POST", `/api/public/staff-invitations/${inviteToken}/accept`, null, { password: staffPassword });
  console.log("staff member added");

  //one stay checked in and one checked out through the real key events of the simulator
  await waitFor("the key box to come online", async () =>
    (await call("GET", "/api/key-boxes", token)).some((item) => item.id === box.id && item.online));
  const inCodes = await call("POST", `/api/reservations/${checkedIn.id}/access-code`, token);
  simulator.send(`arrival 1 ${inCodes.arrivalCode}`);
  await waitFor("the first check-in", async () => (await statusOf(token, checkedIn.id)) === "CHECKED_IN");
  const outCodes = await call("POST", `/api/reservations/${checkedOut.id}/access-code`, token);
  simulator.send(`arrival 2 ${outCodes.arrivalCode}`);
  await waitFor("the second check-in", async () => (await statusOf(token, checkedOut.id)) === "CHECKED_IN");
  simulator.send(`departure 2 ${outCodes.departureCode}`);
  await waitFor("the check-out", async () => (await statusOf(token, checkedOut.id)) === "CHECKED_OUT");
  console.log("check-in and check-out done through the simulator");

  //the staff member starts the cleaning made by the check-out: two items done and one photo
  const staffToken = await login(STAFF_EMAIL, staffPassword);
  const range = `from=${encodeURIComponent(localInstant(-1, 0))}&to=${encodeURIComponent(localInstant(30, 0))}`;
  let tasks = [];
  await waitFor("the cleaning task", async () => {
    tasks = await call("GET", `/api/staff/cleaning/tasks?${range}`, staffToken);
    return tasks.length > 0;
  });
  const task = tasks[0];
  await call("PATCH", `/api/staff/cleaning/tasks/${task.id}`, staffToken, { status: "IN_PROGRESS" });
  const items = await call("GET", `/api/staff/cleaning/tasks/${task.id}/checklist`, staffToken);
  for (const item of items.slice(0, 2)) {
    await call("PATCH", `/api/staff/cleaning/tasks/${task.id}/checklist/${item.id}`, staffToken, { done: true });
  }
  const photo = new FormData();
  photo.append("file", new Blob([readFileSync(path.join(demoImages, "cabin-bedroom.jpg"))], { type: "image/jpeg" }),
    "cabin-bedroom.jpg");
  await call("POST", `/api/staff/cleaning/tasks/${task.id}/photos`, staffToken, photo);
  console.log("cleaning started by the staff member");

  //device alerts, newest last: the box loses its link for a while, then a door is opened without unlock
  //and stays open past smartkey.door-alert.open-limit (60s on the test stack), so the backend watchdog alerts
  simulator.send("crash");
  await waitFor("the key box to be marked offline", async () =>
    (await call("GET", "/api/key-boxes", token)).some((item) => item.id === box.id && !item.online), 180_000);
  simulator.send("connect");
  await waitFor("the key box to come back", async () =>
    (await call("GET", "/api/key-boxes", token)).some((item) => item.id === box.id && item.online));
  //an unlock covers the door for two minutes (smartkey.device.unlock-grace), so the forced opening waits for it
  await sleep(130_000);
  simulator.send("door-open 2");
  const alertTypes = async () => (await call("GET", `/api/key-boxes/${box.id}/alerts`, token)).map((item) => item.type);
  await waitFor("the forced door alert", async () => (await alertTypes()).includes("UNAUTHORIZED_DOOR_OPEN"));
  //the watchdog runs every 30 seconds, the door stays open until its alert exists
  await waitFor("the door left open alert", async () => (await alertTypes()).includes("DOOR_LEFT_OPEN"), 240_000);
  simulator.send("door-close 2");
  await sleep(2000);
  console.log("device alerts added");

  mkdirSync(stateDir, { recursive: true });
  writeFileSync(statePath, JSON.stringify({ guestPath: new URL(guestStay.guestReservationUrl).pathname,
    staffEmail: STAFF_EMAIL, staffPassword, slug }, null, 2));
  console.log("seed finished");
}

const EMAIL = /[\w.+-]+@[\w-]+(\.[\w-]+)+/g;
const CODE = /\b\d{6,8}\b/g;
const TOKEN = /\b[A-Za-z0-9_-]{32,}\b/g;

//hides emails, pins and tokens in the visible text and in the form fields
async function maskSensitive(page) {
  await page.evaluate(({ email, code, token }) => {
    const patterns = [new RegExp(email, "g"), new RegExp(code, "g"), new RegExp(token, "g")];
    const clean = (text) => patterns.reduce((value, pattern) => value.replace(pattern, "•••"), text);
    const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
    for (let node = walker.nextNode(); node; node = walker.nextNode()) {
      const cleaned = clean(node.nodeValue);
      if (cleaned !== node.nodeValue) node.nodeValue = cleaned;
    }
    for (const field of document.querySelectorAll("input, textarea")) {
      if (field.type === "password") field.value = "";
      else if (field.value && clean(field.value) !== field.value) field.value = clean(field.value);
    }
  }, { email: EMAIL.source, code: CODE.source, token: TOKEN.source });
}

//a screen that still shows sensitive text after masking is not saved
async function assertClean(page, name) {
  const text = await page.evaluate(() => document.body.innerText);
  for (const pattern of [EMAIL, CODE, TOKEN]) {
    pattern.lastIndex = 0;
    if (pattern.test(text)) throw new Error(`${name}: sensitive text is still visible, the screenshot was not saved`);
  }
}

//some screens keep a request open (the preview frame), so the idle wait is only a best effort
async function settle(page) {
  await page.waitForLoadState("networkidle", { timeout: 5000 }).catch(() => {});
}

async function shoot(page, name) {
  if (only && !only.includes(name.slice(0, 2))) {
    console.log(`skipped ${name}`);
    return;
  }
  await settle(page);
  //no hover effect from the last click
  await page.mouse.move(VIEWPORT.width - 2, VIEWPORT.height - 2);
  await page.waitForTimeout(800);
  await maskSensitive(page);
  await assertClean(page, name);
  await page.screenshot({ path: path.join(outputDir, name) });
  console.log(`saved ${name}`);
}

async function newPage(browser) {
  const context = await browser.newContext({ viewport: VIEWPORT, locale: "en-GB", timezoneId: ZONE });
  await context.addCookies([{ name: "lang", value: "en", url: site }]);
  return context.newPage();
}

async function signIn(page, email, password, landing) {
  await page.goto(`${site}/login`);
  await page.getByLabel("Email").fill(email);
  await page.getByLabel("Password").fill(password);
  await page.getByRole("button", { name: "Sign in" }).click();
  await page.waitForURL(landing, { timeout: 60_000 });
  await settle(page);
}

async function openSection(page, name) {
  const escaped = name.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
  await page.getByRole("navigation").getByRole("button", { name: new RegExp(`^${escaped}`) }).click();
  await settle(page);
  await page.waitForTimeout(1000);
}

async function setPeriod(page, fromDay, toDay, button) {
  await page.getByLabel("From", { exact: true }).fill(localDate(fromDay));
  await page.getByLabel("To", { exact: true }).fill(localDate(toDay));
  await page.getByRole("button", { name: button, exact: true }).click();
  await settle(page);
}

async function scrollToHeading(page, text) {
  await page.getByText(text, { exact: true }).first().evaluate((element) => {
    window.scrollTo(0, element.getBoundingClientRect().top + window.scrollY - 24);
  });
  await page.waitForTimeout(500);
}

//adds the extra demo key boxes that are still missing, so a second run does not fail
async function addExtraBoxes() {
  const token = await login(ownerEmail, ownerPassword);
  const existing = (await call("GET", "/api/key-boxes", token)).map((box) => box.deviceId);
  const extra = [["demo-box-2", "Key box - parking area"], ["demo-box-3", "Key box - riverside path"],
    ["demo-box-4", "Key box - workshop"], ["demo-box-5", "Key box - guest house"]];
  for (const [deviceId, name] of extra) {
    if (!existing.includes(deviceId)) await call("POST", "/api/key-boxes", token, { deviceId, name });
  }
}

//the key box is shown online only while the simulator that seeded it is still connected
async function capture() {
  if (!existsSync(statePath)) fail("run the seed step first");
  const state = JSON.parse(readFileSync(statePath, "utf8"));
  const { chromium } = await import("@playwright/test");
  const browser = await chromium.launch();
  mkdirSync(outputDir, { recursive: true });
  try {
    const owner = await newPage(browser);
    await signIn(owner, ownerEmail, ownerPassword, /\/owner$/);

    await openSection(owner, "Calendar & reservations");
    await setPeriod(owner, -2, 12, "Update");
    await owner.getByRole("button", { name: "Timeline", exact: true }).click();
    await scrollToHeading(owner, "Calendar and list");
    await shoot(owner, "10-owner-calendar.png");

    await openSection(owner, "Notifications");
    await owner.evaluate(() => window.scrollTo(0, 0));
    await shoot(owner, "12-owner-alerts.png");

    await openSection(owner, "Devices & messages");
    await owner.locator("summary").filter({ hasText: "Key box - main gate" }).click();
    await owner.evaluate(() => window.scrollTo(0, 0));
    await shoot(owner, "13-owner-devices.png");

    //more key boxes, all open, make the left column as long as the templates so the frame has no empty half
    await addExtraBoxes();
    await owner.reload();
    await openSection(owner, "Devices & messages");
    for (const summary of await owner.locator("details > summary").all()) await summary.click();
    await scrollToHeading(owner, "Templates");
    //the arrival instructions template, its preview uses sample values and no access code
    const arrivalTemplate = owner.locator('section[aria-label^="D3"]');
    await arrivalTemplate.getByRole("button", { name: "Preview", exact: true }).click();
    await settle(owner);
    await scrollToHeading(owner, "Templates");
    await shoot(owner, "16-message-templates.png");

    await openSection(owner, "Reports");
    await setPeriod(owner, -14, 30, "Update");
    await owner.evaluate(() => window.scrollTo(0, 0));
    await shoot(owner, "17-owner-reports.png");

    const guest = await newPage(browser);
    await guest.goto(site + state.guestPath);
    await shoot(guest, "14-guest-reservation-page.png");

    const staff = await newPage(browser);
    await signIn(staff, state.staffEmail, state.staffPassword, /\/staff/);
    //the cleaning account of the seed has no reservation grant (one grant per invitation), its empty list must stay out of the frame
    await staff.locator("summary").filter({ hasText: "Listă de verificare" }).first().click();
    await staff.locator("main figure img").first().waitFor({ state: "visible", timeout: 30_000 });
    await staff.evaluate(() => window.scrollTo(0, 0));
    const emptyListTop = await staff.getByText("Rezervări alocate pentru citire").evaluate((element) => element.getBoundingClientRect().top);
    if (emptyListTop < VIEWPORT.height) throw new Error("15-staff-portal.png: the empty reservation list is still in the frame");
    await shoot(staff, "15-staff-portal.png");

    const visitor = await newPage(browser);
    await visitor.goto(`${site}/p/${state.slug}`);
    await settle(visitor);
    await scrollToHeading(visitor, "Find the right stay");
    await shoot(visitor, "18-public-property-page.png");
  } finally {
    await browser.close();
  }
}

//seed and capture with the same simulator, so the box stays online and keeps its real slot state
async function seedAndCapture() {
  const simulator = await seed();
  try {
    await capture();
  } finally {
    await simulator.stop();
  }
}

async function seedOnly() {
  const simulator = await seed();
  await simulator.stop();
}

const action = process.argv[2];
if (!ownerPassword) fail("set SMARTKEY_CAPTURE_PASSWORD (the demo owner password)");
if (action === "all") await seedAndCapture();
else if (action === "seed") await seedOnly();
else if (action === "capture") await capture();
else fail("usage: node scripts/capture-screenshots.mjs all|seed|capture");
