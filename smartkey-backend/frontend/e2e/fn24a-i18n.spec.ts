import { expect, test, type Locator, type Page } from "@playwright/test";
import { ownerEmail, ownerPassword, signInAsOwner } from "./session-helpers";

//a click before the page is hydrated does nothing, so the click is repeated until the new language shows
async function switchLanguage(page: Page, language: "RO" | "EN", expected: Locator) {
  await expect(async () => {
    await page.getByRole("button", { name: language, exact: true }).click();
    await expect(expected).toBeVisible({ timeout: 1500 });
  }).toPass({ timeout: 15_000 });
}

test.describe("language switcher on the 404 page", () => {
  for (const path of ["/p/does-not-exist", "/no-such-page"]) {
    test(`${path} switches to English and back without a reload`, async ({ page }) => {
      await page.goto(path);
      await expect(page.getByRole("heading", { name: "Pagina nu a fost găsită" })).toBeVisible();
      await switchLanguage(page, "EN", page.getByRole("heading", { name: "Page not found" }));
      await expect(page.locator("html")).toHaveAttribute("lang", "en");
      await switchLanguage(page, "RO", page.getByRole("heading", { name: "Pagina nu a fost găsită" }));
      await expect(page.locator("html")).toHaveAttribute("lang", "ro");
    });
  }
});

test.describe("language switcher on the account pages", () => {
  test("/login is Romanian by default and follows the switcher, also after a reload", async ({ page }) => {
    await page.goto("/login");
    await expect(page.getByRole("heading", { name: "Portal proprietar" })).toBeVisible();
    await expect(page.getByRole("button", { name: "Autentificare" })).toBeVisible();
    await switchLanguage(page, "EN", page.getByRole("heading", { name: "Owner portal" }));
    await expect(page.getByLabel("Password")).toBeVisible();
    await expect(page.getByRole("button", { name: "Sign in" })).toBeVisible();
    await expect(page.getByRole("link", { name: "I forgot my password" })).toBeVisible();
    await page.reload();
    await expect(page.getByRole("button", { name: "Sign in" })).toBeVisible();
    await switchLanguage(page, "RO", page.getByRole("button", { name: "Autentificare" }));
  });

  const pages = [
    ["/auth/register", "Create your owner account", "Creează contul de proprietar"],
    ["/auth/forgot-password", "Reset your password", "Resetează parola"],
    ["/auth/reset-password?token=e2e-token", "Choose a new password", "Alege o parolă nouă"],
    ["/auth/verify?token=e2e-token", "Verify your email address", "Verifică adresa de email"],
  ] as const;
  for (const [path, english, romanian] of pages) {
    test(`${path} is translated`, async ({ page }) => {
      await page.goto(path);
      await expect(page.getByRole("heading", { name: romanian })).toBeVisible();
      await switchLanguage(page, "EN", page.getByRole("heading", { name: english }));
      await expect(page.getByText("Secure access to manage your property and reservations.")).toBeVisible();
    });
  }

  test("a wrong sign-in shows the answer of the api and the form stays in English", async ({ page }) => {
    await page.goto("/login");
    await switchLanguage(page, "EN", page.getByRole("button", { name: "Sign in" }));
    await page.getByLabel("Email").fill("nobody@example.test");
    await page.getByLabel("Password").fill("a-wrong-password-123");
    await page.getByRole("button", { name: "Sign in" }).click();
    await expect(page.getByRole("alert")).toBeVisible();
    await expect(page.getByRole("button", { name: "Sign in" })).toBeVisible();
  });
});

test.describe("owner portal shell", () => {
  test("the menu, the groups, the header and the toast close button follow the switcher", async ({ page }) => {
    await page.goto("/login");
    await switchLanguage(page, "EN", page.getByRole("button", { name: "Sign in" }));
    await page.getByLabel("Email").fill(ownerEmail);
    await page.getByLabel("Password").fill(ownerPassword);
    await page.getByRole("button", { name: "Sign in" }).click();
    await expect(page).toHaveURL(/\/owner$/, { timeout: 30_000 });
    await expect(page.getByRole("heading", { name: "Pensiunea Codru" })).toBeVisible();

    const nav = page.getByRole("navigation", { name: "Owner menu" });
    await expect(nav.getByText("Operations", { exact: true })).toBeVisible();
    await expect(nav.getByText("Finance & Audit", { exact: true })).toBeVisible();
    await expect(nav.getByRole("button", { name: "Calendar & reservations" })).toBeVisible();
    await expect(page.getByText("Manage reservations, your property and operations.")).toBeVisible();
    await expect(page.getByRole("link", { name: "Public preview" })).toBeVisible();
    await expect(page.getByRole("button", { name: "Sign out" })).toBeVisible();

    //the mock api has no expenses endpoint, so this section raises an error toast
    await nav.getByRole("button", { name: "Expenses & profit" }).click();
    const toast = page.getByTestId("toast").first();
    await expect(toast).toBeVisible();
    await expect(toast.getByRole("button", { name: "Dismiss notification" })).toBeVisible();

    await page.reload();
    await expect(page.getByRole("navigation", { name: "Owner menu" })).toBeVisible();
    await switchLanguage(page, "RO", page.getByRole("navigation", { name: "Meniu proprietar" }).getByText("Operare", { exact: true }));
    await expect(page.getByRole("button", { name: "Deconectare" })).toBeVisible();
  });

  test("the portal stays Romanian when no language was chosen", async ({ page }) => {
    await signInAsOwner(page);
    await expect(page.getByRole("navigation", { name: "Meniu proprietar" })).toBeVisible();
    await expect(page.getByRole("button", { name: "Deconectare" })).toBeVisible();
    await expect(page.locator("html")).toHaveAttribute("lang", "ro");
  });
});

//the sections of the owner portal follow the language of the switcher, the mock api answers only part of the endpoints
async function signInInEnglish(page: Page) {
  await page.goto("/login");
  await switchLanguage(page, "EN", page.getByRole("button", { name: "Sign in" }));
  await page.getByLabel("Email").fill(ownerEmail);
  await page.getByLabel("Password").fill(ownerPassword);
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page).toHaveURL(/\/owner$/, { timeout: 30_000 });
  await expect(page.getByRole("heading", { name: "Pensiunea Codru" })).toBeVisible();
}

async function openSection(page: Page, menu: string, title: string) {
  await page.getByRole("navigation", { name: menu }).getByRole("button", { name: title }).click();
}

test.describe("owner portal sections", () => {
  test("the dashboard, the property form, the calendar and the devices are in English and come back in Romanian", async ({ page }) => {
    await signInInEnglish(page);

    await expect(page.getByRole("heading", { name: "Upcoming stays" })).toBeVisible();
    await expect(page.getByRole("heading", { name: "Initial setup" })).toBeVisible();
    await expect(page.getByText("Pending requests")).toBeVisible();

    await openSection(page, "Owner menu", "Property");
    await expect(page.getByLabel(/Property name/)).toBeVisible();
    await expect(page.getByLabel(/Time zone/)).toHaveValue("Europe/Bucharest");
    await expect(page.getByRole("button", { name: "Save the profile" })).toBeVisible();
    await expect(page.getByRole("heading", { name: "Publishing" })).toBeVisible();
    await page.getByLabel(/Property name/).fill("");
    await page.getByLabel(/Property name/).blur();
    await expect(page.getByText("This field is required.").first()).toBeVisible();

    await openSection(page, "Owner menu", "Calendar & reservations");
    await expect(page.getByRole("heading", { name: "Calendar and list" })).toBeVisible();
    await expect(page.getByLabel("Calendar legend")).toContainText("Online reservation");
    await page.getByText("Add a reservation, block or hold").click();
    await expect(page.getByRole("heading", { name: "Add a manual reservation" })).toBeVisible();
    await expect(page.getByRole("button", { name: "Create the reservation" })).toBeVisible();
    await expect(page.getByRole("heading", { name: "Block the period" })).toBeVisible();
    await expect(page.getByText("There are no reservations that match the filters and the chosen range.")).toBeVisible();

    await openSection(page, "Owner menu", "Devices & messages");
    await expect(page.getByRole("heading", { name: "Device status" })).toBeVisible();
    await expect(page.getByRole("button", { name: "Register the box" })).toBeVisible();
    await expect(page.getByText("There are no key boxes registered for the owner.")).toBeVisible();
    await expect(page.getByRole("heading", { name: "Messages to guests" })).toBeVisible();

    await openSection(page, "Owner menu", "Pricing");
    await expect(page.getByRole("heading", { name: "Pricing per cabin" })).toBeVisible();
    await expect(page.getByRole("button", { name: "Save the rates" })).toBeVisible();
    await expect(page.getByRole("heading", { name: "Add an extra" })).toBeVisible();

    //back to Romanian: the open section and the menu change without a reload
    await switchLanguage(page, "RO", page.getByRole("heading", { name: "Tarife pe cabană" }));
    await expect(page.getByRole("button", { name: "Salvează tarifele" })).toBeVisible();
    await expect(page.getByRole("heading", { name: "Adaugă un extra" })).toBeVisible();
    await openSection(page, "Meniu proprietar", "Dispozitive & mesaje");
    await expect(page.getByRole("heading", { name: "Starea dispozitivelor" })).toBeVisible();
    await expect(page.getByRole("button", { name: "Înregistrează cutia" })).toBeVisible();
  });

  test("the English choice survives a reload and the finance sections are translated", async ({ page }) => {
    await signInInEnglish(page);
    await openSection(page, "Owner menu", "Payments");
    await expect(page.getByRole("heading", { name: "Recorded payments" })).toBeVisible();
    await expect(page.getByText("Choose a range that includes reservations.")).toBeVisible();

    await page.reload();
    await expect(page.getByRole("navigation", { name: "Owner menu" })).toBeVisible();
    await openSection(page, "Owner menu", "Cabins & photos");
    await expect(page.getByRole("heading", { name: "Your cabins" })).toBeVisible();
    await expect(page.getByRole("button", { name: "Create the cabin" })).toBeVisible();
    await openSection(page, "Owner menu", "Reports");
    await expect(page.getByRole("heading", { name: "Booking value and collections" })).toBeVisible();
    await expect(page.getByRole("button", { name: "Save PDF" })).toBeVisible();
    await openSection(page, "Owner menu", "iCal sync");
    await expect(page.getByRole("heading", { name: "Import an external calendar" })).toBeVisible();
    await openSection(page, "Owner menu", "Team");
    await expect(page.getByRole("heading", { name: "Invite staff" })).toBeVisible();
    await expect(page.getByRole("option", { name: "Read reservations" })).toHaveCount(1);
  });

  test("the Romanian portal stays unchanged by default", async ({ page }) => {
    await signInAsOwner(page);
    await expect(page.getByRole("heading", { name: "Următoarele sejururi" })).toBeVisible();
    await openSection(page, "Meniu proprietar", "Calendar & rezervări");
    await expect(page.getByRole("heading", { name: "Calendar și listă" })).toBeVisible();
    //the create forms wait behind the add panel, so the list stays in reach
    await expect(page.getByRole("button", { name: "Creează rezervarea" })).toBeHidden();
    await page.getByText("Adaugă rezervare, blocare sau hold").click();
    await expect(page.getByRole("button", { name: "Creează rezervarea" })).toBeVisible();
    await openSection(page, "Meniu proprietar", "Proprietate");
    await expect(page.getByLabel(/Numele proprietății/)).toBeVisible();
  });
});
