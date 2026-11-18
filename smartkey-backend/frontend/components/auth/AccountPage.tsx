"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { FormEvent, useState } from "react";
import { useAuth } from "../../lib/auth";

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
  const token = search.get("token");
  const passwordError = passwordIssue(password);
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
      setError("Parolele nu coincid.");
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
        if (response.status !== 202) throw new Error(await responseError(response));
        setNotice("Contul a fost creat. Verifică emailul pentru linkul de activare înainte de autentificare.");
      } else if (mode === "forgot") {
        const response = await fetch("/api/auth/password-reset/request", {
          method: "POST", headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ email: value("email") }),
        });
        if (!response.ok) throw new Error(await responseError(response));
        setNotice("Dacă adresa aparține unui cont, vei primi instrucțiuni de resetare.");
      } else if (mode === "verify" && token) {
        const response = await fetch("/api/auth/verify-email", {
          method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ token }),
        });
        if (!response.ok) throw new Error(await responseError(response));
        setNotice("Adresa a fost verificată. Te poți autentifica.");
      } else if (mode === "reset" && token) {
        const response = await fetch("/api/auth/password-reset/complete", {
          method: "POST", headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ token, newPassword: value("password") }),
        });
        if (!response.ok) throw new Error(await responseError(response));
        setNotice("Parola a fost schimbată. Te poți autentifica.");
      }
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : "Cererea nu a putut fi finalizată.");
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
        throw new Error("Ai trimis prea multe solicitări. Așteaptă puțin și încearcă din nou.");
      }
      if (!response.ok) throw new Error(await responseError(response));
      setNotice("Dacă adresa poate primi un link de activare, vei primi unul în curând.");
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : "Solicitarea nu a putut fi finalizată.");
    } finally {
      setResending(false);
    }
  }

  const title: Record<Mode, string> = {
    login: "Portal proprietar", register: "Creează contul de proprietar", verify: "Verifică adresa de email",
    forgot: "Resetează parola", reset: "Alege o parolă nouă",
  };
  const resetComplete = mode === "reset" && notice !== "";

  return <main className="container mx-auto max-w-xl px-5 py-14">
    <Link href="/" className="eyebrow">SmartKey Stays</Link>
    <section className="card mt-5 p-7 sm:p-9">
      <h1 className="text-3xl font-bold text-emerald-950">{title[mode]}</h1>
      <p className="mt-2 text-sm text-stone-600">Acces securizat pentru administrarea proprietății și rezervărilor.</p>

      {mode === "verify" && <>
        {token ? <form onSubmit={submit} className="mt-7 grid gap-5">
          <p className="notice text-sm">Linkul de verificare este de unică folosință și expiră. Dacă nu mai este valid, solicită un link nou mai jos.</p>
          {!notice && <button className="button w-full" disabled={busy}>{busy ? "Se verifică…" : "Verifică emailul"}</button>}
        </form> : <p className="notice mt-7 text-sm">Linkul nu conține un token de verificare. Poți solicita un link nou mai jos.</p>}
        <form onSubmit={resendVerification} className="mt-6 grid gap-4 border-t border-stone-200 pt-6">
          <h2 className="font-bold text-emerald-950">Retrimitere link de activare</h2>
          <Field name="email" label="Email" type="email" autoComplete="email" value={resendEmail} onChange={(event) => setResendEmail(event.target.value)} />
          <button className="button button-secondary w-full" disabled={resending}>{resending ? "Se trimite…" : "Solicită un link nou"}</button>
        </form>
        {error && <p role="alert" className="error mt-4 text-sm">{error}</p>}
        {notice && <p role="status" className="notice mt-4 text-sm">{notice}</p>}
      </>}

      {mode !== "verify" && <form onSubmit={submit} className="mt-7 grid gap-5">
        {mode === "register" && <Field name="propertyName" label="Numele proprietății" autoComplete="organization" minLength={2} maxLength={120} />}
        {["login", "register", "forgot"].includes(mode) && <Field name="email" label="Email" type="email" autoComplete="email" maxLength={254} />}
        {["login", "register", "reset"].includes(mode) && <Field name="password" label={mode === "reset" ? "Parola nouă" : "Parola"} type="password" autoComplete={mode === "login" ? "current-password" : "new-password"} minLength={12} value={password} onChange={(event) => setPassword(event.target.value)} />}
        {mode === "register" && password && passwordError && <p role="alert" className="error text-sm">{passwordError}</p>}
        {mode === "reset" && <>
          {!token && <p role="alert" className="error text-sm">Linkul nu conține un token de resetare. Solicită unul nou.</p>}
          <Field name="confirmation" label="Confirmă parola nouă" type="password" autoComplete="new-password" minLength={12} value={confirmation} onChange={(event) => setConfirmation(event.target.value)} />
          {password && passwordError && <p role="alert" className="error text-sm">{passwordError}</p>}
          {confirmation && password !== confirmation && <p role="alert" className="error text-sm">Parolele nu coincid.</p>}
        </>}
        {error && <p role="alert" className="error text-sm">{error}</p>}
        {notice && <p role="status" className="notice text-sm">{notice}</p>}
        {!resetComplete && <button className="button w-full" disabled={busy || (mode === "reset" && resetInvalid) || (mode === "register" && Boolean(passwordError))}>
          {busy ? "Se procesează…" : mode === "login" ? "Autentificare" : mode === "register" ? "Creează cont" : mode === "forgot" ? "Trimite instrucțiunile" : "Schimbă parola"}
        </button>}
      </form>}

      {mode === "login" && <div className="mt-6 flex flex-wrap gap-4 text-sm"><Link className="text-emerald-800 underline" href="/auth/forgot-password">Am uitat parola</Link><Link className="text-emerald-800 underline" href="/auth/register">Creează un cont</Link></div>}
      {mode === "register" && <Link className="mt-6 inline-block text-sm text-emerald-800 underline" href="/login">Ai deja cont? Autentifică-te</Link>}
      {mode === "forgot" && <Link className="mt-6 inline-block text-sm text-emerald-800 underline" href="/login">Înapoi la autentificare</Link>}
      {mode === "reset" && (resetComplete
        ? <Link className="button mt-6 w-full" href="/login">Autentifică-te</Link>
        : <div className="mt-6 flex flex-wrap gap-4 text-sm"><Link className="text-emerald-800 underline" href="/auth/forgot-password">Solicită un link nou</Link><Link className="text-emerald-800 underline" href="/login">Înapoi la autentificare</Link></div>)}
      {(mode === "verify" || mode === "reset") && <Link className="mt-6 inline-block text-sm text-emerald-800 underline" href="/login">Înapoi la autentificare</Link>}
    </section>
  </main>;
}

function Field({ name, label, type = "text", autoComplete, minLength, maxLength, value, onChange }: {
  name: string; label: string; type?: string; autoComplete?: string; minLength?: number; maxLength?: number;
  value?: string; onChange?: (event: React.ChangeEvent<HTMLInputElement>) => void;
}) {
  return <div className="field"><label htmlFor={name}>{label}</label><input id={name} name={name} type={type} autoComplete={autoComplete} minLength={minLength} maxLength={maxLength} value={value} onChange={onChange} required /></div>;
}

function passwordIssue(password: string) {
  if (password.length > 0 && password.length < 12) return "Parola trebuie să aibă cel puțin 12 caractere.";
  if (new TextEncoder().encode(password).length > 72) return "Parola nu poate depăși 72 de bytes în UTF-8.";
  return "";
}

async function responseError(response: Response) {
  const body = await response.json().catch(() => ({})) as { detail?: string; message?: string };
  return body.detail ?? body.message ?? `Cererea a eșuat (${response.status}).`;
}
