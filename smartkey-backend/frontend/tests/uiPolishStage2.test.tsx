import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { AccountPage } from "@/components/auth/AccountPage";
import { OverviewSection } from "@/components/owner/OverviewSection";
import { Rows } from "@/components/owner/OwnerFormParts";
import { CabinGallery } from "@/components/public/CabinGallery";
import { ReservationForm } from "@/components/public/ReservationForm";
import type { PublicCabin, PublicProperty } from "@/lib/api/types";
import { LocaleProvider } from "@/lib/i18n/context";
import { en } from "@/lib/i18n/en";
import { ro } from "@/lib/i18n/ro";

vi.mock("next/link", () => ({ default: ({ href, children, ...props }: React.AnchorHTMLAttributes<HTMLAnchorElement> & { href: string }) => <a href={href} {...props}>{children}</a> }));
vi.mock("next/image", () => ({ default: ({ alt }: { alt: string }) => <span role="img" aria-label={alt} /> }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn(), refresh: vi.fn() }),
  useSearchParams: () => new URLSearchParams(""),
}));
vi.mock("@/lib/auth", () => ({ useAuth: () => ({ signIn: vi.fn() }) }));
vi.mock("@/lib/api/client", () => ({ createReservation: vi.fn(), getQuote: vi.fn(), cancelGuestReservation: vi.fn() }));

afterEach(() => cleanup());

const property = {
  slug: "p", name: "P", description: "", location: "Brașov", publicEmail: null, publicPhone: null, checkInTime: "15:00:00",
  checkOutTime: "11:00:00", timezone: "Europe/Bucharest", currency: "EUR", termsVersion: "t1", termsText: "t",
  cancellationPolicyVersion: "c1", cancellationPolicy: "c", guestCancellationEnabled: true, cancellationDeadlineHours: 24,
  paymentMethods: [{ method: "CASH", instructions: "x" }], featuredCabins: [], faq: [],
} as unknown as PublicProperty;
const cabin = { id: "c1", name: "Cabana", capacity: 4, photos: [], facilities: [] } as unknown as PublicCabin;

describe("auth page typography", () => {
  it("uses the display face for the title, without extra side padding", () => {
    render(<AccountPage mode="login" />);
    expect(screen.getByRole("heading", { level: 1 })).toHaveClass("font-display");
    expect(screen.getByRole("main").className).not.toContain("px-5");
  });

  //the page header already carries the brand, the card does not repeat it
  it("does not repeat the brand inside the card", () => {
    render(<AccountPage mode="login" />);
    expect(screen.queryByRole("link", { name: "SmartKey Stays" })).toBeNull();
    expect(document.querySelector(".auth-card")).not.toBeNull();
  });

  it("lets the owner reveal the typed password", () => {
    render(<AccountPage mode="login" />);
    const password = screen.getByLabelText("Parola");
    expect(password).toHaveAttribute("type", "password");
    //the name avoids the word of the field label, so a label lookup never catches this button
    fireEvent.click(screen.getByRole("button", { name: "Arată caracterele" }));
    expect(password).toHaveAttribute("type", "text");
    fireEvent.click(screen.getByRole("button", { name: "Ascunde caracterele" }));
    expect(password).toHaveAttribute("type", "password");
  });

  it("explains the password rules before the first keystroke when a password is being chosen", () => {
    const { unmount } = render(<AccountPage mode="register" />);
    const password = screen.getByLabelText("Parola");
    expect(password).toHaveAttribute("aria-describedby", "password-hint");
    expect(screen.getByText("Cel puțin 12 caractere, cel mult 72 de bytes în UTF-8.")).toHaveAttribute("id", "password-hint");
    unmount();

    //signing in needs no rules, the account already exists
    render(<AccountPage mode="login" />);
    expect(screen.getByLabelText("Parola")).not.toHaveAttribute("aria-describedby");
  });
});

describe("booking form", () => {
  function form() {
    render(<ReservationForm property={property} cabin={cabin} initialCheckIn="2027-06-01" initialCheckOut="2027-06-03" />);
    return screen.getByLabelText("Număr oaspeți");
  }

  it("has no eyebrow label above the title", () => {
    form();
    expect(document.querySelector(".eyebrow")).toBeNull();
    expect(screen.getByRole("heading", { level: 2 })).toHaveClass("font-display");
  });

  it("flags too many guests inline as soon as the number is typed", () => {
    const input = form();
    expect(input).not.toHaveAttribute("aria-invalid");
    fireEvent.change(input, { target: { value: "5" } });
    expect(input).toHaveAttribute("aria-invalid", "true");
    expect(input).toHaveAttribute("aria-describedby", "guest-count-error");
    expect(screen.getByRole("alert")).toHaveTextContent("Cabana găzduiește cel mult 4 oaspeți.");
    fireEvent.change(input, { target: { value: "4" } });
    expect(input).not.toHaveAttribute("aria-invalid");
    expect(screen.queryByRole("alert")).toBeNull();
  });
});

describe("owner overview", () => {
  const dashboard = {
    counts: { pending: 1, arrivals: 0, checked_in: 0, departures: 0, payments_due: 2, payments_overdue: 3, alerts_24h: 0 },
    activeCabins: 1, upcoming: [], cabinStates: [], alerts: [],
    paymentsDue: [
      { reservationId: "a", kind: "DEPOSIT", guestName: "Ana", cabinName: "C1", dueAt: "2027-06-01T10:00:00Z", overdue: true },
      { reservationId: "b", kind: "BALANCE", guestName: "Dan", cabinName: "C2", dueAt: "2027-06-02T10:00:00Z", overdue: false },
    ],
  };

  function overview(data: Record<string, unknown>) {
    render(<OverviewSection dashboard={data} property={null} cabins={[]} pricing={{}} setSection={() => undefined} />);
  }
  const numberOf = (label: string) => screen.getByText(label).nextElementSibling as HTMLElement;

  it("colours a figure only when it is above zero and asks for action", () => {
    overview(dashboard);
    expect(numberOf("Plăți restante")).toHaveClass("text-red-800");
    expect(numberOf("Alerte (24 h)")).not.toHaveClass("text-red-800");
    expect(numberOf("Plăți scadente în 7 zile")).not.toHaveClass("text-red-800");
  });

  it("uses the shared badge classes for overdue and due soon", () => {
    overview(dashboard);
    expect(screen.getByText("Plată restantă")).toHaveClass("badge", "badge-danger");
    expect(screen.getByText("Scadentă în curând")).toHaveClass("badge", "badge-warn");
  });
});

describe("empty states", () => {
  it("shows an empty table in the neutral notice style", () => {
    render(<Rows rows={[]} empty="Nimic aici" fields={["status"]} />);
    expect(screen.getByText("Nimic aici")).toHaveClass("notice", "notice-empty");
  });
});

describe("cabin gallery thumbnails", () => {
  it("are plain buttons so they never submit a surrounding form", () => {
    render(<CabinGallery name="Cabana" photos={[{ id: "1", url: "/a.jpg", order: 1 }, { id: "2", url: "/b.jpg", order: 2 }]} />);
    for (const button of screen.getAllByRole("button")) expect(button).toHaveAttribute("type", "button");
  });
});

describe("skip link text", () => {
  it("exists in both languages", () => {
    expect(ro["skip.content"]).toBe("Sari la conținut");
    expect(en["skip.content"]).toBe("Skip to content");
  });

  it("is translated when the page is in English", () => {
    render(<LocaleProvider locale="en"><Rows rows={[]} empty={en["skip.content"]} fields={["status"]} /></LocaleProvider>);
    expect(screen.getByText("Skip to content")).toBeInTheDocument();
  });
});
