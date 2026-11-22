import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { PublicCabin, PublicProperty } from "@/lib/api/types";
import { amountText, formatStayRange } from "@/lib/booking";
import { makeT } from "@/lib/i18n";
import { reservationDisplayStatus } from "@/lib/status";
import { messageLogRows } from "@/components/owner/message-log";

const mocks = vi.hoisted(() => ({
  locale: "ro" as "ro" | "en",
  pathname: "/" as string | null,
  property: vi.fn(),
  cabins: vi.fn(),
  serverGet: vi.fn(),
}));

vi.mock("next/link", () => ({ default: ({ href, children, ...props }: React.AnchorHTMLAttributes<HTMLAnchorElement> & { href: string }) => <a href={href} {...props}>{children}</a> }));
vi.mock("next/image", () => ({ default: ({ alt }: { alt: string }) => <span role="img" aria-label={alt} /> }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), refresh: vi.fn() }),
  usePathname: () => mocks.pathname,
  notFound: () => { throw new Error("not found"); },
}));
vi.mock("@/lib/i18n/server", async () => {
  const { makeT: translator } = await import("@/lib/i18n");
  return { getTranslator: async () => ({ locale: mocks.locale, t: translator(mocks.locale) }) };
});
vi.mock("@/lib/api/public-data", () => ({ getPublicProperty: mocks.property, getPublicCabins: mocks.cabins }));
vi.mock("@/lib/api/client", () => ({ serverGet: mocks.serverGet }));

const property = {
  slug: "codru", name: "Pensiunea Codru", description: "Liniște", location: "Brașov", publicEmail: null, publicPhone: null,
  checkInTime: "15:00:00", checkOutTime: "11:00:00", timezone: "Europe/Bucharest", currency: "EUR",
  termsVersion: "v1", termsText: "Termeni", cancellationPolicyVersion: "v1", cancellationPolicy: "Anulare",
  guestCancellationEnabled: true, cancellationDeadlineHours: 24, paymentMethods: [], featuredCabins: [], faq: [],
} as unknown as PublicProperty;

function cabin(id: string, name: string): PublicCabin {
  return {
    id, propertySlug: "codru", propertyName: "Pensiunea Codru", location: "Brașov", name, description: "", capacity: 2,
    facilities: [], houseRules: "", timezone: "Europe/Bucharest", currency: "EUR", checkInTime: "15:00:00",
    checkOutTime: "11:00:00", photos: [{ id: "p", url: "/p.jpg", order: 1 }], startingPricePerNight: 200, startingPriceCurrency: "EUR",
  };
}

beforeEach(() => {
  vi.clearAllMocks();
  mocks.locale = "ro";
  mocks.pathname = "/";
});
afterEach(() => { cleanup(); vi.unstubAllGlobals(); });

describe("fn-29 formatting helpers", () => {
  it("writes a stay range for people in both languages", () => {
    expect(formatStayRange("2026-11-26", "2026-11-28", "ro")).toMatch(/^26\s?–\s?28 nov\. 2026$/);
    expect(formatStayRange("2026-11-26", "2026-11-28", "en")).toMatch(/^26\s?–\s?28 Nov 2026$/);
  });

  it("formats portal amounts with two decimals and the currency", () => {
    expect(amountText(0, "EUR", "ro")).toMatch(/^0,00\sEUR$/);
    expect(amountText(400, "EUR", "en")).toBe("€400.00");
    expect(amountText(12.5, null, "ro")).toBe("12,50");
    expect(amountText(null, "EUR", "ro")).toBe("—");
  });

  it("marks only a pending request whose check-in has passed as expired", () => {
    const now = Date.parse("2026-11-22T12:00:00Z");
    expect(reservationDisplayStatus("PENDING", "2026-11-20T15:00:00Z", now)).toBe("PENDING_EXPIRED");
    expect(reservationDisplayStatus("PENDING", "2026-12-20T15:00:00Z", now)).toBe("PENDING");
    expect(reservationDisplayStatus("CONFIRMED", "2026-11-20T15:00:00Z", now)).toBe("CONFIRMED");
    expect(makeT("ro")("status.PENDING_EXPIRED")).toBe("Expirată – check-in depășit");
    expect(makeT("en")("status.PENDING_EXPIRED")).toBe("Expired – check-in passed");
  });

  it("turns the message codes of the log into plain words", () => {
    const [row] = messageLogRows([{ type: "D7_CANCELLATION", lastError: "RESERVATION_CANCELLED", status: "CANCELLED" }], "ro");
    expect(row.type).toBe("Anulare rezervare");
    expect(row.lastError).toBe("Rezervarea a fost anulată");
    const [english] = messageLogRows([{ type: "D2A_REQUEST_RECEIVED", lastError: "SOMETHING_NEW" }], "en");
    expect(english.type).toBe("Reservation request received");
    expect(english.lastError).toBe("Technical error (SOMETHING_NEW)");
  });
});

describe("property page", () => {
  it("shows every active cabin when none is featured, with its price and an availability button", async () => {
    mocks.property.mockResolvedValue(property);
    mocks.cabins.mockResolvedValue([cabin("c1", "Cabana Molid"), cabin("c2", "Cabana Brad")]);
    const { default: PropertyPage } = await import("@/app/p/[slug]/page");
    render(await PropertyPage({ params: Promise.resolve({ slug: "codru" }) }));
    expect(screen.getByRole("heading", { level: 2, name: "Cabanele noastre" })).toBeInTheDocument();
    expect(screen.getAllByTestId("cabin-starting-price")[0]).toHaveTextContent("De la 200,00 EUR / noapte");
    //one button per card, plus the link next to the section title
    expect(screen.getAllByRole("link", { name: "Vezi disponibilitatea" })).toHaveLength(3);
    expect(screen.getAllByRole("link", { name: "Vezi disponibilitatea" }).filter((link) => link.classList.contains("button"))).toHaveLength(2);
    expect(screen.queryByText(/Nu sunt cabane/)).toBeNull();
    //the policy titles no longer show the internal version
    expect(screen.getByText("Termeni și condiții")).toBeInTheDocument();
    expect(screen.queryByText(/v1/)).toBeNull();
  });

  it("keeps the featured choice of the owner when there is one", async () => {
    mocks.property.mockResolvedValue({ ...property, featuredCabins: [{ id: "c2", name: "Cabana Brad", description: "", capacity: 2, imageUrl: null }] });
    mocks.cabins.mockResolvedValue([cabin("c1", "Cabana Molid"), cabin("c2", "Cabana Brad")]);
    const { default: PropertyPage } = await import("@/app/p/[slug]/page");
    render(await PropertyPage({ params: Promise.resolve({ slug: "codru" }) }));
    expect(screen.getByRole("heading", { level: 2, name: "Cabane recomandate" })).toBeInTheDocument();
    expect(screen.getByRole("heading", { level: 3, name: "Cabana Brad" })).toBeInTheDocument();
    expect(screen.queryByRole("heading", { level: 3, name: "Cabana Molid" })).toBeNull();
  });

  it("explains an empty property instead of showing an empty grid", async () => {
    mocks.property.mockResolvedValue(property);
    mocks.cabins.mockResolvedValue([]);
    const { default: PropertyPage } = await import("@/app/p/[slug]/page");
    render(await PropertyPage({ params: Promise.resolve({ slug: "codru" }) }));
    expect(screen.getByText(/Nu sunt cabane disponibile momentan/)).toBeInTheDocument();
  });
});

describe("search page", () => {
  const query = { checkIn: "2026-11-26", checkOut: "2026-11-29", guests: "2" };

  it("keeps the searched values in the form, names the dates for people and prices the stay", async () => {
    mocks.serverGet.mockImplementation(async (path: string) => path.includes("/quote?")
      ? { currency: "EUR", nights: 3, total: 600 }
      : [cabin("c1", "Cabana Molid")]);
    const { default: SearchPage } = await import("@/app/p/[slug]/search/page");
    render(await SearchPage({ params: Promise.resolve({ slug: "codru" }), searchParams: Promise.resolve(query) }));
    expect(screen.getByLabelText("Sosire")).toHaveValue("2026-11-26");
    expect(screen.getByLabelText("Plecare")).toHaveValue("2026-11-29");
    expect(screen.getByLabelText("Oaspeți")).toHaveValue(2);
    expect(screen.getByText(/Rezultate pentru 26\s?–\s?29 nov\. 2026 · 2 oaspeți/)).toBeInTheDocument();
    expect(screen.queryByText(/2026-11-26/)).toBeNull();
    expect(screen.getByTestId("cabin-stay-total")).toHaveTextContent("600,00 EUR total · 3 nopți");
    //the quote is asked with the check-in and check-out hours of the cabin
    const quotePath = mocks.serverGet.mock.calls.map(([path]) => String(path)).find((path) => path.includes("/quote?")) ?? "";
    const params = new URLSearchParams(quotePath.split("?")[1]);
    expect(params.get("checkIn")).toBe("2026-11-26T13:00:00.000Z");
    expect(params.get("checkOut")).toBe("2026-11-29T09:00:00.000Z");
    //the dates travel to the cabin page
    const details = screen.getByRole("link", { name: "Detalii și rezervare" });
    expect(details.getAttribute("href")).toBe("/p/codru/cabins/c1?checkIn=2026-11-26&checkOut=2026-11-29&guests=2");
  });

  it("still lists the cabin when the price cannot be calculated", async () => {
    mocks.serverGet.mockImplementation(async (path: string) => {
      if (path.includes("/quote?")) throw new Error("no pricing");
      return [cabin("c1", "Cabana Molid")];
    });
    const { default: SearchPage } = await import("@/app/p/[slug]/search/page");
    render(await SearchPage({ params: Promise.resolve({ slug: "codru" }), searchParams: Promise.resolve(query) }));
    expect(screen.getByRole("heading", { name: "Cabana Molid" })).toBeInTheDocument();
    expect(screen.queryByTestId("cabin-stay-total")).toBeNull();
  });

  it("writes the english range in english", async () => {
    mocks.locale = "en";
    mocks.serverGet.mockImplementation(async (path: string) => path.includes("/quote?") ? { currency: "EUR", nights: 2, total: 400 } : [cabin("c1", "Cabana Molid")]);
    const { default: SearchPage } = await import("@/app/p/[slug]/search/page");
    const { LocaleProvider } = await import("@/lib/i18n/context");
    //the layout gives the client cards the chosen language
    render(<LocaleProvider locale="en">{await SearchPage({ params: Promise.resolve({ slug: "codru" }), searchParams: Promise.resolve({ ...query, checkOut: "2026-11-28" }) })}</LocaleProvider>);
    expect(screen.getByText(/Results for 26\s?–\s?28 Nov 2026 · 2 guests/)).toBeInTheDocument();
    expect(screen.getByTestId("cabin-stay-total")).toHaveTextContent("€400.00 total · 2 nights");
  });
});

describe("session restore by route", () => {
  async function renderProvider() {
    const { AuthProvider, useAuth } = await import("@/lib/auth");
    function Probe() { const auth = useAuth(); return <output>{auth.ready ? "ready" : "waiting"}</output>; }
    return render(<AuthProvider><Probe /></AuthProvider>);
  }

  it.each(["/", "/p/codru", "/p/codru/search", "/login", "/reservations/token"])("does not call the refresh endpoint on %s", async (path) => {
    mocks.pathname = path;
    const fetchMock = vi.fn();
    vi.stubGlobal("fetch", fetchMock);
    await renderProvider();
    await new Promise((resolve) => setTimeout(resolve, 20));
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it.each(["/owner", "/staff"])("restores the session on %s", async (path) => {
    mocks.pathname = path;
    const fetchMock = vi.fn().mockResolvedValue(new Response(null, { status: 401 }));
    vi.stubGlobal("fetch", fetchMock);
    await renderProvider();
    await waitFor(() => expect(screen.getByText("ready")).toBeInTheDocument());
    expect(fetchMock).toHaveBeenCalledWith("/api/auth/refresh", expect.objectContaining({ method: "POST" }));
  });
});

describe("cabin page consent", () => {
  it("gives every consent box a label sized for a finger", async () => {
    const { ReservationForm } = await import("@/components/public/ReservationForm");
    render(<ReservationForm property={property} cabin={cabin("c1", "Cabana Molid")} initialCheckIn="2027-06-01" initialCheckOut="2027-06-03" />);
    const confirm = screen.getByRole("group", { name: "Confirmare" });
    const boxes = within(confirm).getAllByRole("checkbox");
    expect(boxes).toHaveLength(3);
    for (const box of boxes) expect(box.closest("label")).toHaveClass("consent-check");
    fireEvent.click(within(confirm).getByText("Accept termenii sejurului."));
    expect(boxes[0]).toBeChecked();
    expect(within(confirm).getByText("Termeni și condiții")).toBeInTheDocument();
  });
});
