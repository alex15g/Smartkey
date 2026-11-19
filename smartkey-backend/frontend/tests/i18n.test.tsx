import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { LanguageSwitcher } from "@/components/LanguageSwitcher";
import { GuestCheckInForm, checkInErrorMessage } from "@/components/public/GuestCheckInForm";
import { GuestHouseGuide } from "@/components/public/GuestHouseGuide";
import { GuestReservationActions } from "@/components/public/GuestReservationActions";
import { GuestStayTimeRequests, stayTimeErrorMessage } from "@/components/public/GuestStayTimeRequests";
import { SearchForm } from "@/components/public/SearchForm";
import { formatStayDate } from "@/lib/booking";
import { browserLocale, hasMessage, intlLocale, makeT, normalizeLocale, translate } from "@/lib/i18n";
import { LocaleProvider } from "@/lib/i18n/context";
import { en } from "@/lib/i18n/en";
import { ro } from "@/lib/i18n/ro";
import { paymentStatusLabel } from "@/lib/payment-status";

const mocks = vi.hoisted(() => ({ refresh: vi.fn(), push: vi.fn(), submitGuestCheckIn: vi.fn(), requestGuestStayTime: vi.fn() }));
vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh: mocks.refresh, push: mocks.push }) }));
vi.mock("@/lib/api/client", () => ({
  submitGuestCheckIn: mocks.submitGuestCheckIn, requestGuestStayTime: mocks.requestGuestStayTime, cancelGuestReservation: vi.fn(),
}));

const placeholders = (text: string) => [...text.matchAll(/\{(\w+)\}/g)].map((match) => match[1]).sort();

beforeEach(() => { mocks.refresh.mockReset(); document.cookie = "lang=; path=/; max-age=0"; });
afterEach(() => cleanup());

describe("dictionaries", () => {
  it("have the same keys in romanian and english", () => {
    expect(Object.keys(en).sort()).toEqual(Object.keys(ro).sort());
  });

  it("have no empty text and the same placeholders in both languages", () => {
    for (const key of Object.keys(ro) as (keyof typeof ro)[]) {
      expect(ro[key].trim().length, key).toBeGreaterThan(0);
      expect(en[key].trim().length, key).toBeGreaterThan(0);
      expect(placeholders(en[key]), key).toEqual(placeholders(ro[key]));
    }
  });

  it("keep seven weekday labels in the calendar", () => {
    expect(ro["calendar.weekdays"].split(",")).toHaveLength(7);
    expect(en["calendar.weekdays"].split(",")).toHaveLength(7);
  });
});

describe("translate helpers", () => {
  it("fills the placeholders and keeps unknown ones", () => {
    expect(translate("en", "cabin.upTo", { count: 4 })).toBe("Up to 4 guests");
    expect(translate("ro", "cabin.upTo", { count: 4 })).toBe("Până la 4 oaspeți");
    expect(translate("en", "cabin.upTo", {})).toBe("Up to {count} guests");
    expect(makeT("en")("nav.owner")).toBe("Owner portal");
  });

  it("falls back to romanian for an unknown language", () => {
    expect(normalizeLocale("en")).toBe("en");
    expect(normalizeLocale("fr")).toBe("ro");
    expect(normalizeLocale(undefined)).toBe("ro");
    expect(normalizeLocale(null)).toBe("ro");
  });

  it("maps the language to an intl locale and knows the message keys", () => {
    expect(intlLocale("ro")).toBe("ro-RO");
    expect(intlLocale("en")).toBe("en-GB");
    expect(hasMessage("payStatus.PAID")).toBe(true);
    expect(hasMessage("payStatus.UNKNOWN")).toBe(false);
  });

  it("reads the language from the cookie in the browser", () => {
    expect(browserLocale()).toBe("ro");
    document.cookie = "lang=en; path=/";
    expect(browserLocale()).toBe("en");
    document.cookie = "lang=xx; path=/";
    expect(browserLocale()).toBe("ro");
  });

  it("translates the payment status and formats the date by language", () => {
    expect(paymentStatusLabel("PAID")).toBe("Achitat");
    expect(paymentStatusLabel("PAID", "en")).toBe("Paid");
    expect(paymentStatusLabel("SOMETHING_NEW", "en")).toBe("SOMETHING_NEW");
    expect(formatStayDate("2026-12-20T12:00:00Z", "UTC", "ro")).toContain("dec");
    expect(formatStayDate("2026-12-20T12:00:00Z", "UTC", "en")).toContain("Dec");
  });

  it("translates the backend rules messages", () => {
    expect(stayTimeErrorMessage("the time is too far from the standard time", "en")).toBe("The requested time is too far from the standard time.");
    expect(stayTimeErrorMessage("the time is too far", "ro")).toBe("Ora cerută este prea departe de ora standard.");
    expect(stayTimeErrorMessage("other", "en")).toBe("other");
    expect(checkInErrorMessage("online check-in is not possible for this reservation", "en")).toContain("no longer available");
  });
});

describe("language switcher", () => {
  it("marks the current language and stores the other one in a cookie", () => {
    render(<LocaleProvider locale="ro"><LanguageSwitcher /></LocaleProvider>);
    expect(screen.getByRole("button", { name: "RO" })).toHaveAttribute("aria-pressed", "true");
    expect(screen.getByRole("button", { name: "EN" })).toHaveAttribute("aria-pressed", "false");

    fireEvent.click(screen.getByRole("button", { name: "EN" }));
    expect(document.cookie).toContain("lang=en");
    expect(mocks.refresh).toHaveBeenCalledTimes(1);
  });

  it("does nothing when the current language is chosen again", () => {
    render(<LocaleProvider locale="en"><LanguageSwitcher /></LocaleProvider>);
    expect(screen.getByRole("group", { name: "Site language" })).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "EN" }));
    expect(document.cookie).not.toContain("lang=");
    expect(mocks.refresh).not.toHaveBeenCalled();
  });
});

describe("components in english", () => {
  it("renders the search form in english and keeps romanian without a provider", () => {
    render(<LocaleProvider locale="en"><SearchForm slug="p" /></LocaleProvider>);
    expect(screen.getByLabelText("Check-in")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Search availability" })).toBeInTheDocument();
    cleanup();
    render(<SearchForm slug="p" />);
    expect(screen.getByRole("button", { name: "Caută disponibilitate" })).toBeInTheDocument();
  });

  it("shows the english search error for invalid dates", async () => {
    render(<LocaleProvider locale="en"><SearchForm slug="p" /></LocaleProvider>);
    await waitFor(() => expect(screen.getByRole("button", { name: "Search availability" })).toBeEnabled());
    fireEvent.click(screen.getByRole("button", { name: "Search availability" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Choose valid dates and at least one guest.");
  });

  it("renders the check-in form and the guide in english", () => {
    render(<LocaleProvider locale="en">
      <GuestCheckInForm token="t" allowed houseRules={null} checkIn={null} />
      <GuestHouseGuide sections={[{ title: "Wi-Fi", body: "x" }]} />
    </LocaleProvider>);
    expect(screen.getByText("Online check-in")).toBeInTheDocument();
    expect(screen.getByLabelText("I have read and accept the house rules.")).toBeInTheDocument();
    expect(screen.getByText("House guide")).toBeInTheDocument();
  });

  it("renders the stay time requests in english", () => {
    render(<LocaleProvider locale="en">
      <GuestStayTimeRequests token="t" timezone="UTC" earlyAllowed lateAllowed={false}
        requests={[{ kind: "EARLY_CHECK_IN", status: "PENDING", requestedAt: "2026-12-01T10:00:00Z", decisionReason: null }]} />
    </LocaleProvider>);
    expect(screen.getByText("Early check-in or late check-out")).toBeInTheDocument();
    expect(screen.getByText(/Waiting for the host/)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Send the request" })).toBeInTheDocument();
  });

  it("renders the cancel button in english", () => {
    render(<LocaleProvider locale="en"><GuestReservationActions token="t" allowed /></LocaleProvider>);
    expect(screen.getByRole("button", { name: "Cancel the booking" })).toBeInTheDocument();
  });
});
