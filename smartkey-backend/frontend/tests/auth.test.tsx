import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AccountPage } from "@/components/auth/AccountPage";

const mocks = vi.hoisted(() => ({
  replace: vi.fn(),
  signIn: vi.fn(),
  token: "verify-token",
}));

vi.mock("next/link", () => ({ default: ({ href, children, ...props }: React.AnchorHTMLAttributes<HTMLAnchorElement> & { href: string }) => <a href={href} {...props}>{children}</a> }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: mocks.replace }),
  useSearchParams: () => new URLSearchParams(mocks.token ? `token=${mocks.token}` : ""),
}));
vi.mock("@/lib/auth", () => ({ useAuth: () => ({ signIn: mocks.signIn }) }));

function response(status: number, body: unknown = {}) {
  return new Response(status === 204 ? null : JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });
}

beforeEach(() => {
  vi.clearAllMocks();
  mocks.token = "verify-token";
  vi.stubGlobal("fetch", vi.fn());
});

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});

describe("account forms", () => {
  it("submits registration and explains email verification after 202", async () => {
    vi.mocked(fetch).mockResolvedValue(response(202, { message: "accepted" }));
    render(<AccountPage mode="register" />);
    fireEvent.change(screen.getByLabelText("Numele proprietății"), { target: { value: "Cabana mea" } });
    fireEvent.change(screen.getByLabelText("Email"), { target: { value: "owner@example.com" } });
    fireEvent.change(screen.getByLabelText("Parola"), { target: { value: "a-strong-password" } });
    fireEvent.click(screen.getByRole("button", { name: "Creează cont" }));
    expect(await screen.findByRole("status")).toHaveTextContent(/verifică emailul/i);
    expect(fetch).toHaveBeenCalledWith("/api/auth/register", expect.objectContaining({
      method: "POST", body: JSON.stringify({ email: "owner@example.com", password: "a-strong-password", propertyName: "Cabana mea" }),
    }));
  });

  it("blocks registration passwords above the backend UTF-8 byte limit", () => {
    render(<AccountPage mode="register" />);
    fireEvent.change(screen.getByLabelText("Parola"), { target: { value: "ă".repeat(37) } });
    expect(screen.getByRole("button", { name: "Creează cont" })).toBeDisabled();
    expect(screen.getByRole("alert")).toHaveTextContent("Parola este prea lungă");
    expect(fetch).not.toHaveBeenCalled();
  });

  it("allows 64 plain characters and blocks the 65th", () => {
    render(<AccountPage mode="register" />);
    fireEvent.change(screen.getByLabelText("Parola"), { target: { value: "a".repeat(64) } });
    expect(screen.queryByRole("alert")).toBeNull();
    fireEvent.change(screen.getByLabelText("Parola"), { target: { value: "a".repeat(65) } });
    expect(screen.getByRole("alert")).toHaveTextContent("cel mult 64 de caractere");
    expect(screen.getByRole("button", { name: "Creează cont" })).toBeDisabled();
  });

  it("submits verification token and shows invalid-token errors", async () => {
    vi.mocked(fetch).mockResolvedValueOnce(response(204));
    render(<AccountPage mode="verify" />);
    fireEvent.click(screen.getByRole("button", { name: "Verifică emailul" }));
    expect(await screen.findByRole("status")).toHaveTextContent("Adresa a fost verificată");
    expect(fetch).toHaveBeenCalledWith("/api/auth/verify-email", expect.objectContaining({
      body: JSON.stringify({ token: "verify-token" }),
    }));

    cleanup();
    vi.mocked(fetch).mockResolvedValueOnce(response(400, { detail: "The account action link is invalid or expired" }));
    render(<AccountPage mode="verify" />);
    fireEvent.click(screen.getByRole("button", { name: "Verifică emailul" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("invalid or expired");
  });

  it("resends verification without disclosing account existence and handles rate limiting", async () => {
    vi.mocked(fetch).mockResolvedValueOnce(response(202));
    render(<AccountPage mode="verify" />);
    fireEvent.change(screen.getByLabelText("Email"), { target: { value: "owner@example.com" } });
    fireEvent.click(screen.getByRole("button", { name: "Solicită un link nou" }));
    expect(await screen.findByRole("status")).toHaveTextContent("Dacă adresa poate primi");
    expect(fetch).toHaveBeenCalledWith("/api/auth/verification/resend", expect.objectContaining({
      body: JSON.stringify({ email: "owner@example.com" }),
    }));

    vi.mocked(fetch).mockResolvedValueOnce(response(429));
    fireEvent.click(screen.getByRole("button", { name: "Solicită un link nou" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("prea multe solicitări");
    expect(screen.queryByText(/nu există un cont/i)).not.toBeInTheDocument();
  });

  it.each([
    [401, "Invalid email or password", "Email sau parolă incorecte."],
    [403, "Verify your email before signing in", "Confirmă adresa de email înainte de autentificare."],
    [429, "Too many attempts", "Ai trimis prea multe solicitări. Așteaptă puțin și încearcă din nou."],
  ])("answers a %i sign-in failure in the chosen language", async (status, apiText, expected) => {
    mocks.signIn.mockRejectedValueOnce(Object.assign(new Error(apiText), { status }));
    render(<AccountPage mode="login" />);
    fireEvent.change(screen.getByLabelText("Email"), { target: { value: "owner@example.com" } });
    fireEvent.change(screen.getByLabelText("Parola"), { target: { value: "a-strong-password" } });
    fireEvent.click(screen.getByRole("button", { name: "Autentificare" }));
    expect(await screen.findByRole("alert")).toHaveTextContent(expected);
    expect(screen.queryByText(apiText)).not.toBeInTheDocument();
  });

  it("shows the api text for a 403 that is not about the email and for other statuses", async () => {
    mocks.signIn.mockRejectedValueOnce(Object.assign(new Error("Origin not allowed"), { status: 403 }));
    render(<AccountPage mode="login" />);
    fireEvent.change(screen.getByLabelText("Email"), { target: { value: "owner@example.com" } });
    fireEvent.change(screen.getByLabelText("Parola"), { target: { value: "a-strong-password" } });
    fireEvent.click(screen.getByRole("button", { name: "Autentificare" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Origin not allowed");
  });

  it("logs in, handles unverified-account errors, and routes by role", async () => {
    mocks.signIn.mockRejectedValueOnce(new Error("Verify your email before signing in"));
    render(<AccountPage mode="login" />);
    fireEvent.change(screen.getByLabelText("Email"), { target: { value: "owner@example.com" } });
    fireEvent.change(screen.getByLabelText("Parola"), { target: { value: "a-strong-password" } });
    fireEvent.click(screen.getByRole("button", { name: "Autentificare" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Verify your email");

    mocks.signIn.mockResolvedValueOnce("STAFF");
    fireEvent.click(screen.getByRole("button", { name: "Autentificare" }));
    await waitFor(() => expect(mocks.replace).toHaveBeenCalledWith("/staff"));
  });

  it("requests password reset and shows a generic success message", async () => {
    vi.mocked(fetch).mockResolvedValue(response(202));
    render(<AccountPage mode="forgot" />);
    fireEvent.change(screen.getByLabelText("Email"), { target: { value: "owner@example.com" } });
    fireEvent.click(screen.getByRole("button", { name: "Trimite instrucțiunile" }));
    expect(await screen.findByRole("status")).toHaveTextContent("Dacă adresa aparține unui cont");
    expect(fetch).toHaveBeenCalledWith("/api/auth/password-reset/request", expect.objectContaining({
      body: JSON.stringify({ email: "owner@example.com" }),
    }));
  });

  it("requires a reset token and matching valid passwords", async () => {
    mocks.token = "";
    render(<AccountPage mode="reset" />);
    expect(screen.getByRole("button", { name: "Schimbă parola" })).toBeDisabled();
    expect(screen.getByRole("link", { name: "Solicită un link nou" })).toHaveAttribute("href", "/auth/forgot-password");
    cleanup();

    mocks.token = "reset-token";
    vi.mocked(fetch).mockResolvedValueOnce(response(400, { detail: "The account action link is invalid or expired" }));
    render(<AccountPage mode="reset" />);
    fireEvent.change(screen.getByLabelText("Parola nouă"), { target: { value: "a-strong-password" } });
    fireEvent.change(screen.getByLabelText("Confirmă parola nouă"), { target: { value: "a-different-password" } });
    expect(screen.getByRole("button", { name: "Schimbă parola" })).toBeDisabled();
    fireEvent.change(screen.getByLabelText("Confirmă parola nouă"), { target: { value: "a-strong-password" } });
    fireEvent.click(screen.getByRole("button", { name: "Schimbă parola" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("invalid or expired");
    expect(fetch).toHaveBeenCalledWith("/api/auth/password-reset/complete", expect.objectContaining({
      body: JSON.stringify({ token: "reset-token", newPassword: "a-strong-password" }),
    }));
  });

  it("shows login navigation after successful password reset", async () => {
    vi.mocked(fetch).mockResolvedValueOnce(response(204));
    render(<AccountPage mode="reset" />);
    fireEvent.change(screen.getByLabelText("Parola nouă"), { target: { value: "a-strong-password" } });
    fireEvent.change(screen.getByLabelText("Confirmă parola nouă"), { target: { value: "a-strong-password" } });
    fireEvent.click(screen.getByRole("button", { name: "Schimbă parola" }));
    expect(await screen.findByRole("status")).toHaveTextContent("Parola a fost schimbată");
    expect(screen.getByRole("link", { name: "Autentifică-te" })).toHaveAttribute("href", "/login");
  });
});
