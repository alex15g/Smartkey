import { act, cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AccountPage } from "@/components/auth/AccountPage";
import { OwnerSelectField } from "@/components/owner/OwnerField";
import { Rows, SelectField, formatValue } from "@/components/owner/OwnerFormParts";
import { OwnerSidebar } from "@/components/owner/OwnerSidebar";
import { sectionGroups } from "@/components/owner/owner-sections";
import { SkeletonGroup } from "@/components/ui/Skeleton";
import { StatusBadge } from "@/components/ui/StatusBadge";
import { ToastProvider, useToast } from "@/components/ui/Toast";
import { LocaleProvider } from "@/lib/i18n/context";
import { en } from "@/lib/i18n/en";
import { ownerEn } from "@/lib/i18n/owner-en";
import { ownerRo } from "@/lib/i18n/owner-ro";
import { ro } from "@/lib/i18n/ro";

const mocks = vi.hoisted(() => ({ replace: vi.fn(), signIn: vi.fn(), token: "tok-1" }));
vi.mock("next/link", () => ({ default: ({ href, children, ...props }: React.AnchorHTMLAttributes<HTMLAnchorElement> & { href: string }) => <a href={href} {...props}>{children}</a> }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: mocks.replace }),
  useSearchParams: () => new URLSearchParams(mocks.token ? `token=${mocks.token}` : ""),
}));
vi.mock("@/lib/auth", () => ({ useAuth: () => ({ signIn: mocks.signIn }) }));

const inEnglish = (node: React.ReactNode) => <LocaleProvider locale="en">{node}</LocaleProvider>;

function response(status: number, body: unknown = {}) {
  return new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });
}

beforeEach(() => { vi.clearAllMocks(); mocks.token = "tok-1"; vi.stubGlobal("fetch", vi.fn()); });
afterEach(() => { cleanup(); vi.unstubAllGlobals(); });

describe("portal dictionaries", () => {
  it("have the same keys, no empty text and the same placeholders in romanian and english", () => {
    expect(Object.keys(ownerEn).sort()).toEqual(Object.keys(ownerRo).sort());
    const placeholders = (text: string) => [...text.matchAll(/\{(\w+)\}/g)].map((match) => match[1]).sort();
    for (const key of Object.keys(ownerRo) as (keyof typeof ownerRo)[]) {
      expect(ownerEn[key], key).not.toBe("");
      expect(placeholders(ownerEn[key]), key).toEqual(placeholders(ownerRo[key]));
    }
    for (const key of Object.keys(ro).filter((name) => name.startsWith("auth.")) as (keyof typeof ro)[]) {
      expect(en[key], key).not.toBe("");
      expect(placeholders(en[key]), key).toEqual(placeholders(ro[key]));
    }
  });

  it("are part of the main dictionaries and every sidebar title has a text in both languages", () => {
    for (const group of sectionGroups) {
      expect(ro[group.titleKey]).toBeTruthy();
      expect(en[group.titleKey]).toBeTruthy();
      for (const [, titleKey] of group.items) {
        expect(ro[titleKey]).toBeTruthy();
        expect(en[titleKey]).toBeTruthy();
      }
    }
  });
});

describe("account pages in romanian (default) and english", () => {
  it("keeps the romanian text without a provider", () => {
    render(<AccountPage mode="login" />);
    expect(screen.getByRole("heading", { name: "Portal proprietar" })).toBeInTheDocument();
    expect(screen.getByLabelText("Parola")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Autentificare" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Am uitat parola" })).toBeInTheDocument();
  });

  it("translates the sign in page", () => {
    render(inEnglish(<AccountPage mode="login" />));
    expect(screen.getByRole("heading", { name: "Owner portal" })).toBeInTheDocument();
    expect(screen.getByText("Secure access to manage your property and reservations.")).toBeInTheDocument();
    expect(screen.getByLabelText("Email")).toBeInTheDocument();
    expect(screen.getByLabelText("Password")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Sign in" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "I forgot my password" })).toHaveAttribute("href", "/auth/forgot-password");
    expect(screen.getByRole("link", { name: "Create an account" })).toHaveAttribute("href", "/auth/register");
  });

  it("translates the registration page, its password rules and the success notice", async () => {
    vi.mocked(fetch).mockResolvedValue(response(202, {}));
    render(inEnglish(<AccountPage mode="register" />));
    expect(screen.getByRole("heading", { name: "Create your owner account" })).toBeInTheDocument();
    fireEvent.change(screen.getByLabelText("Property name"), { target: { value: "My cabin" } });
    fireEvent.change(screen.getByLabelText("Email"), { target: { value: "owner@example.com" } });
    fireEvent.change(screen.getByLabelText("Password"), { target: { value: "short" } });
    expect(screen.getByRole("alert")).toHaveTextContent("The password must have at least 12 characters.");
    fireEvent.change(screen.getByLabelText("Password"), { target: { value: "ă".repeat(37) } });
    expect(screen.getByRole("alert")).toHaveTextContent("The password cannot exceed 72 bytes in UTF-8.");
    fireEvent.change(screen.getByLabelText("Password"), { target: { value: "a-strong-password" } });
    fireEvent.click(screen.getByRole("button", { name: "Create account" }));
    expect(await screen.findByRole("status")).toHaveTextContent("Your account was created. Check your email for the activation link before signing in.");
    expect(screen.getByRole("link", { name: "Already have an account? Sign in" })).toBeInTheDocument();
  });

  it("translates the forgot password page and its notice", async () => {
    vi.mocked(fetch).mockResolvedValue(response(200, {}));
    render(inEnglish(<AccountPage mode="forgot" />));
    expect(screen.getByRole("heading", { name: "Reset your password" })).toBeInTheDocument();
    fireEvent.change(screen.getByLabelText("Email"), { target: { value: "owner@example.com" } });
    fireEvent.click(screen.getByRole("button", { name: "Send instructions" }));
    expect(await screen.findByRole("status")).toHaveTextContent("If the address belongs to an account, you will receive reset instructions.");
    expect(screen.getByRole("link", { name: "Back to sign in" })).toBeInTheDocument();
  });

  it("translates the reset page, the mismatch message and the final notice", async () => {
    vi.mocked(fetch).mockResolvedValue(response(200, {}));
    render(inEnglish(<AccountPage mode="reset" />));
    expect(screen.getByRole("heading", { name: "Choose a new password" })).toBeInTheDocument();
    fireEvent.change(screen.getByLabelText("New password"), { target: { value: "a-strong-password" } });
    fireEvent.change(screen.getByLabelText("Confirm the new password"), { target: { value: "another-password" } });
    expect(screen.getByRole("alert")).toHaveTextContent("The passwords do not match.");
    fireEvent.change(screen.getByLabelText("Confirm the new password"), { target: { value: "a-strong-password" } });
    fireEvent.click(screen.getByRole("button", { name: "Change password" }));
    expect(await screen.findByRole("status")).toHaveTextContent("Your password was changed. You can sign in now.");
    expect(screen.getByRole("link", { name: "Sign in" })).toHaveAttribute("href", "/login");
  });

  it("explains a reset link without a token in english", () => {
    mocks.token = "";
    render(inEnglish(<AccountPage mode="reset" />));
    expect(screen.getByRole("alert")).toHaveTextContent("The link does not contain a reset token. Request a new one.");
    expect(screen.getByRole("link", { name: "Request a new link" })).toBeInTheDocument();
  });

  it("translates the verification page, the resend form and a rate limit error", async () => {
    vi.mocked(fetch).mockResolvedValue(response(429, {}));
    render(inEnglish(<AccountPage mode="verify" />));
    expect(screen.getByRole("heading", { name: "Verify your email address" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Verify email" })).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "Resend the activation link" })).toBeInTheDocument();
    fireEvent.change(screen.getByLabelText("Email"), { target: { value: "owner@example.com" } });
    fireEvent.click(screen.getByRole("button", { name: "Request a new link" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("You sent too many requests. Wait a moment and try again.");
  });

  it("uses the english fallback when the api gives no message", async () => {
    vi.mocked(fetch).mockResolvedValue(response(500, {}));
    render(inEnglish(<AccountPage mode="forgot" />));
    fireEvent.change(screen.getByLabelText("Email"), { target: { value: "owner@example.com" } });
    fireEvent.click(screen.getByRole("button", { name: "Send instructions" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("The request failed (500).");
  });
});

describe("owner sidebar and shared form parts in english", () => {
  it("translates the menu, the groups and every section title", () => {
    render(inEnglish(<OwnerSidebar active="payments" onSelect={() => undefined} />));
    const groups = Array.from(document.querySelectorAll(".owner-sidebar-group .eyebrow")).map((node) => node.textContent);
    expect(groups).toEqual(["Operations", "Property & Pricing", "Access & Devices", "Finance & Audit"]);
    expect(screen.getByRole("button", { name: "Menu" })).toHaveTextContent("Payments");
    const nav = screen.getByRole("navigation", { name: "Owner menu" });
    expect(nav.querySelectorAll("button")).toHaveLength(22);
    expect(screen.getByRole("button", { name: "Payments" })).toHaveAttribute("aria-current", "page");
    expect(screen.getByRole("button", { name: "Calendar & reservations" })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Plăți" })).not.toBeInTheDocument();
  });

  it("selects a section by its id whatever the language", () => {
    const onSelect = vi.fn();
    render(inEnglish(<OwnerSidebar active="overview" onSelect={onSelect} />));
    fireEvent.click(screen.getByRole("button", { name: "Notifications" }));
    expect(onSelect).toHaveBeenCalledWith("notifications");
  });

  it("translates table columns, yes and no, dates and the choose placeholder", () => {
    render(inEnglish(<>
      <Rows rows={[{ id: "1", guestName: "Ana", checkIn: "2026-11-20T10:00:00Z", active: true, unknownField: "x" }]}
        empty="none" fields={["guestName", "checkIn", "active", "unknownField"]} />
      <SelectField name="cabin" label="Cabin" options={[["a", "A"]]} />
      <OwnerSelectField name="zone" label="Zone" options={["UTC"]} />
    </>));
    expect(screen.getByRole("columnheader", { name: "Guest" })).toBeInTheDocument();
    expect(screen.getByRole("columnheader", { name: "Check-in" })).toBeInTheDocument();
    expect(screen.getByRole("columnheader", { name: "unknownField" })).toBeInTheDocument();
    expect(screen.getByText("Yes")).toBeInTheDocument();
    expect(screen.getByText(new Date("2026-11-20T10:00:00Z").toLocaleString("en-GB"))).toBeInTheDocument();
    expect(screen.getAllByRole("option", { name: "Choose…" })).toHaveLength(2);
  });

  it("keeps the romanian defaults of the table helpers", () => {
    expect(formatValue(true)).toBe("Da");
    expect(formatValue(false)).toBe("Nu");
    render(<Rows rows={[{ id: "1", guestName: "Ana" }]} empty="nimic" fields={["guestName"]} />);
    expect(screen.getByRole("columnheader", { name: "Oaspete" })).toBeInTheDocument();
  });
});

function Trigger() {
  const { notify } = useToast();
  return <button type="button" onClick={() => notify("saved", "ok")}>go</button>;
}

describe("toast, skeleton and status badge follow the language", () => {
  it("labels the toast close button and the loading placeholder in english and romanian", () => {
    vi.useFakeTimers();
    try {
      const view = render(inEnglish(<ToastProvider><Trigger /><SkeletonGroup rows={2} /></ToastProvider>));
      fireEvent.click(screen.getByText("go"));
      act(() => undefined);
      expect(screen.getByRole("button", { name: "Dismiss notification" })).toBeInTheDocument();
      expect(screen.getByText("Loading…")).toBeInTheDocument();
      view.unmount();
      render(<ToastProvider><Trigger /><SkeletonGroup rows={2} /></ToastProvider>);
      fireEvent.click(screen.getByText("go"));
      expect(screen.getByRole("button", { name: "Închide notificarea" })).toBeInTheDocument();
      expect(screen.getByText("Se încarcă…")).toBeInTheDocument();
    } finally {
      vi.useRealTimers();
    }
  });

  it("shows the status text in the chosen language and keeps the status code", async () => {
    render(inEnglish(<><StatusBadge kind="reservation" status="CONFIRMED" /><StatusBadge kind="payment" status="PAID" /></>));
    await waitFor(() => expect(screen.getByText("Confirmed")).toBeInTheDocument());
    expect(screen.getByText("Confirmed")).toHaveAttribute("data-status", "CONFIRMED");
    expect(screen.getByText("Paid")).toBeInTheDocument();
  });
});
