"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { FormEvent, useState } from "react";
import { useAuth } from "../../lib/auth";
import type { Translate } from "../../lib/i18n";
import { useT } from "../../lib/i18n/context";

type Mode = "login" | "register" | "verify" | "forgot" | "reset";

export function AccountPage({ mode }: { mode: Mode }) {
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [busy, setBusy] = useState(false);
  const [resending, setResending] = useState(false);
  const [password, setPassword] = useState("");
  const [confirmation, setConfirmation] = useState("");
  const [resendEmail, setResendEmail] = useState("");
  const search = useSearchParams();
  const router = useRouter();
  const auth = useAuth();
  const t = useT();
  const token = search.get("token");
  const passwordError = passwordIssue(password, t);
  const resetInvalid = !token || password.length < 12 || passwordError !== "" || password !== confirmation;

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError("");
    setNotice("");
    const form = event.currentTarget;
    if (!form.checkValidity()) {
      form.reportValidity();
      return;
    }
    if (["register", "reset"].includes(mode) && passwordError) {
      setError(passwordError);
      return;
    }
    if (mode === "reset" && password !== confirmation) {
      setError(t("auth.mismatch"));
      return;
    }

    setBusy(true);
    const formData = new FormData(form);
    const value = (key: string) => String(formData.get(key) ?? "");
    try {
      if (mode === "login") {
        const role = await auth.signIn(value("email"), value("password"));
        router.replace(role === "STAFF" ? "/staff" : "/owner");
      } else if (mode === "register") {
        const response = await fetch("/api/auth/register", {
          method: "POST", headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ email: value("email"), password: value("password"), propertyName: value("propertyName") }),
        });
        if (response.status !== 202) throw new Error(await responseError(response, t));
        setNotice(t("auth.notice.registered"));
      } else if (mode === "forgot") {
        const response = await fetch("/api/auth/password-reset/request", {
          method: "POST", headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ email: value("email") }),
        });
        if (!response.ok) throw new Error(await responseError(response, t));
        setNotice(t("auth.notice.forgot"));
      } else if (mode === "verify" && token) {
        const response = await fetch("/api/auth/verify-email", {
          method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ token }),
        });
        if (!response.ok) throw new Error(await responseError(response, t));
        setNotice(t("auth.notice.verified"));
      } else if (mode === "reset" && token) {
        const response = await fetch("/api/auth/password-reset/complete", {
          method: "POST", headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ token, newPassword: value("password") }),
        });
        if (!response.ok) throw new Error(await responseError(response, t));
        setNotice(t("auth.notice.resetDone"));
      }
    } catch (reason) {
      setError(errorText(reason, t));
    } finally {
      setBusy(false);
    }
  }

  async function resendVerification(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError("");
    setNotice("");
    const form = event.currentTarget;
    if (!form.checkValidity()) {
      form.reportValidity();
      return;
    }
    setResending(true);
    try {
      const response = await fetch("/api/auth/verification/resend", {
        method: "POST", headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ email: resendEmail }),
      });
      if (response.status === 429) {
        throw new Error(t("auth.err.tooMany"));
      }
      if (!response.ok) throw new Error(await responseError(response, t));
      setNotice(t("auth.notice.resend"));
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : t("auth.err.resend"));
    } finally {
      setResending(false);
    }
  }

  const resetComplete = mode === "reset" && notice !== "";

  return <main className="container py-14">
    <section className="card auth-card mx-auto p-7 sm:p-9">
      <h1 className="font-display text-3xl font-semibold text-emerald-950">{t(`auth.title.${mode}`)}</h1>
      <p className="mt-2 text-sm text-stone-600">{t("auth.subtitle")}</p>

      {mode === "verify" && <>
        {token ? <form onSubmit={submit} className="mt-7 grid gap-5">
          <p className="notice text-sm">{t("auth.verify.info")}</p>
          {!notice && <button className="button w-full" disabled={busy}>{busy ? t("auth.verify.busy") : t("auth.verify.submit")}</button>}
        </form> : <p className="notice mt-7 text-sm">{t("auth.verify.noToken")}</p>}
        <form onSubmit={resendVerification} className="mt-6 grid gap-4 border-t border-stone-200 pt-6">
          <h2 className="font-bold text-emerald-950">{t("auth.resend.title")}</h2>
          <Field name="email" label={t("auth.field.email")} type="email" autoComplete="email" value={resendEmail} onChange={(event) => setResendEmail(event.target.value)} />
          <button className="button button-secondary w-full" disabled={resending}>{resending ? t("auth.resend.busy") : t("auth.resend.submit")}</button>
        </form>
        {error && <p role="alert" className="error mt-4 text-sm">{error}</p>}
        {notice && <p role="status" className="notice mt-4 text-sm">{notice}</p>}
      </>}

      {mode !== "verify" && <form onSubmit={submit} className="mt-7 grid gap-5">
        {mode === "register" && <Field name="propertyName" label={t("auth.field.propertyName")} autoComplete="organization" minLength={2} maxLength={120} />}
        {["login", "register", "forgot"].includes(mode) && <Field name="email" label={t("auth.field.email")} type="email" autoComplete="email" maxLength={254} />}
        {["login", "register", "reset"].includes(mode) && <Field name="password" label={mode === "reset" ? t("auth.field.newPassword") : t("auth.field.password")} type="password" autoComplete={mode === "login" ? "current-password" : "new-password"} minLength={12} value={password} onChange={(event) => setPassword(event.target.value)} reveal hint={mode === "login" ? undefined : t("auth.pwd.rules")} />}
        {mode === "register" && password && passwordError && <p role="alert" className="error text-sm">{passwordError}</p>}
        {mode === "reset" && <>
          {!token && <p role="alert" className="error text-sm">{t("auth.reset.noToken")}</p>}
          <Field name="confirmation" label={t("auth.field.confirmation")} type="password" autoComplete="new-password" minLength={12} value={confirmation} onChange={(event) => setConfirmation(event.target.value)} reveal />
          {password && passwordError && <p role="alert" className="error text-sm">{passwordError}</p>}
          {confirmation && password !== confirmation && <p role="alert" className="error text-sm">{t("auth.mismatch")}</p>}
        </>}
        {error && <p role="alert" className="error text-sm">{error}</p>}
        {notice && <p role="status" className="notice text-sm">{notice}</p>}
        {!resetComplete && <button className="button w-full" disabled={busy || (mode === "reset" && resetInvalid) || (mode === "register" && Boolean(passwordError))}>
          {busy ? t("auth.busy") : t(`auth.submit.${mode as "login" | "register" | "forgot" | "reset"}`)}
        </button>}
      </form>}

      {mode === "login" && <div className="mt-6 flex flex-wrap gap-4 text-sm"><Link className="text-emerald-800 underline" href="/auth/forgot-password">{t("auth.link.forgot")}</Link><Link className="text-emerald-800 underline" href="/auth/register">{t("auth.link.register")}</Link></div>}
      {mode === "register" && <Link className="mt-6 inline-block text-sm text-emerald-800 underline" href="/login">{t("auth.link.haveAccount")}</Link>}
      {mode === "forgot" && <Link className="mt-6 inline-block text-sm text-emerald-800 underline" href="/login">{t("auth.link.back")}</Link>}
      {mode === "reset" && (resetComplete
        ? <Link className="button mt-6 w-full" href="/login">{t("auth.link.signIn")}</Link>
        : <div className="mt-6 flex flex-wrap gap-4 text-sm"><Link className="text-emerald-800 underline" href="/auth/forgot-password">{t("auth.link.newLink")}</Link><Link className="text-emerald-800 underline" href="/login">{t("auth.link.back")}</Link></div>)}
      {(mode === "verify" || mode === "reset") && <Link className="mt-6 inline-block text-sm text-emerald-800 underline" href="/login">{t("auth.link.back")}</Link>}
    </section>
  </main>;
}

//reveal adds a control that shows the typed password, hint explains the rules before the first keystroke
function Field({ name, label, type = "text", autoComplete, minLength, maxLength, value, onChange, hint, reveal = false }: {
  name: string; label: string; type?: string; autoComplete?: string; minLength?: number; maxLength?: number;
  value?: string; onChange?: (event: React.ChangeEvent<HTMLInputElement>) => void; hint?: string; reveal?: boolean;
}) {
  const t = useT();
  const [shown, setShown] = useState(false);
  const hintId = hint ? `${name}-hint` : undefined;
  const input = <input id={name} name={name} type={reveal && shown ? "text" : type} autoComplete={autoComplete}
    minLength={minLength} maxLength={maxLength} value={value} onChange={onChange} aria-describedby={hintId} required />;
  return <div className="field">
    <label htmlFor={name}>{label}</label>
    {reveal
      ? <div className="field-with-action">{input}
        <button type="button" className="field-action" aria-pressed={shown}
          aria-label={shown ? t("auth.pwd.hideAria") : t("auth.pwd.showAria")}
          onClick={() => setShown(!shown)}>{shown ? t("auth.pwd.hide") : t("auth.pwd.show")}</button>
      </div>
      : input}
    {hint && <p className="field-hint" id={hintId}>{hint}</p>}
  </div>;
}

function passwordIssue(password: string, t: Translate) {
  if (password.length > 0 && password.length < 12) return t("auth.pwd.short");
  //64 characters are shown to people, the 72 utf-8 bytes of the backend still apply to accented letters
  if (password.length > 64 || new TextEncoder().encode(password).length > 72) return t("auth.pwd.long");
  return "";
}

//known statuses get a translated answer, any other text from the api is shown as it arrives
function errorText(reason: unknown, t: Translate) {
  if (!(reason instanceof Error)) return t("auth.err.generic");
  const status = (reason as Error & { status?: number }).status;
  if (status === 401) return t("auth.err.credentials");
  if (status === 429) return t("auth.err.tooMany");
  if (status === 403 && reason.message.includes("Verify your email")) return t("auth.err.unverified");
  return reason.message;
}

async function responseError(response: Response, t: Translate) {
  if (response.status === 429) return t("auth.err.tooMany");
  const body = await response.json().catch(() => ({})) as { detail?: string; message?: string };
  return body.detail ?? body.message ?? t("auth.err.failed", { status: response.status });
}
