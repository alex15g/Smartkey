"use client";

import Link from "next/link";
import { FormEvent, useEffect, useState } from "react";
import { useRouter } from "next/navigation";

type Invitation = { email: string; permission: string; cabinName: string };

export default function StaffInvitationPage({ params }: { params: Promise<{ token: string }> }) {
  const router = useRouter();
  const [token, setToken] = useState("");
  const [invitation, setInvitation] = useState<Invitation | null>(null);
  const [password, setPassword] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    let active = true;
    void params.then(({ token: inviteToken }) => {
      if (!active) return;
      setToken(inviteToken);
      return fetch(`/api/public/staff-invitations/${encodeURIComponent(inviteToken)}`, { cache: "no-store" })
        .then(async (response) => {
          if (!response.ok) throw new Error("Invitația nu este validă sau a expirat.");
          return response.json() as Promise<Invitation>;
        }).then((data) => { if (active) setInvitation(data); });
    }).catch((reason: unknown) => { if (active) setError(reason instanceof Error ? reason.message : "Invitația nu s-a putut încărca."); });
    return () => { active = false; };
  }, [params]);

  async function accept(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); setBusy(true); setError("");
    try {
      const response = await fetch(`/api/public/staff-invitations/${encodeURIComponent(token)}/accept`, {
        method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ password }),
      });
      if (!response.ok) throw new Error("Contul nu a putut fi creat. Verifică parola sau cere proprietarului un link nou.");
      router.replace("/login");
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : "Invitația nu a putut fi acceptată.");
    } finally { setBusy(false); }
  }

  return <main className="container mx-auto max-w-xl px-4 py-12"><section className="card p-6"><p className="eyebrow">SmartKey · echipa</p><h1 className="mt-2 text-2xl font-bold text-emerald-950">Invitație pentru personal</h1>{error && <p role="alert" className="mt-4 rounded-lg bg-red-50 p-3 text-sm text-red-800">{error}</p>}{invitation && <><p className="mt-4 text-sm text-stone-600">{invitation.email} · {invitation.cabinName} · {invitation.permission === "CLEANING" ? "Curățenie" : "Citire rezervări"}</p><form className="mt-5 grid gap-3" onSubmit={accept}><label className="field"><span>Alege parola (minimum 12 caractere)</span><input type="password" minLength={12} maxLength={72} value={password} onChange={(event) => setPassword(event.target.value)} required autoComplete="new-password" /></label><button className="button" disabled={busy}>{busy ? "Se creează contul..." : "Acceptă invitația"}</button></form></>}{!invitation && !error && <p className="mt-4 text-sm text-stone-600">Se verifică invitația...</p>}<Link href="/login" className="mt-5 inline-block text-sm text-emerald-800 underline">Înapoi la autentificare</Link></section></main>;
}
