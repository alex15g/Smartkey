"use client";

import { useRouter } from "next/navigation";
import { FormEvent, useState } from "react";
import { submitGuestCheckIn } from "@/lib/api/client";
import type { GuestCheckIn } from "@/lib/api/types";

//backend messages for the online check-in, shown in romanian
export function checkInErrorMessage(message: string) {
  if (message.includes("not possible")) return "Check-in-ul online nu mai este disponibil pentru această rezervare.";
  return message;
}

function shortTime(value: string) {
  return value.slice(0, 5);
}

export function GuestCheckInForm({ token, allowed, houseRules, checkIn }: {
  token: string; allowed: boolean; houseRules: string | null; checkIn: GuestCheckIn | null;
}) {
  const router = useRouter();
  const [arrival, setArrival] = useState(checkIn ? shortTime(checkIn.estimatedArrivalTime) : "");
  const [plate, setPlate] = useState(checkIn?.vehiclePlate ?? "");
  const [accepted, setAccepted] = useState(false);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");
  const [sent, setSent] = useState(false);

  async function submit(event: FormEvent) {
    event.preventDefault();
    setLoading(true); setError(""); setSent(false);
    try {
      await submitGuestCheckIn(token, { estimatedArrivalTime: arrival, vehiclePlate: plate.trim() || undefined, rulesAccepted: accepted });
      setSent(true);
      router.refresh();
    } catch (caught) {
      setError(caught instanceof Error ? checkInErrorMessage(caught.message) : "Check-in-ul nu a putut fi trimis.");
    } finally { setLoading(false); }
  }

  if (!allowed && !checkIn) return null;
  return <div className="mt-6 border-t border-stone-200 pt-5">
    <h3 className="font-bold">Check-in online</h3>
    {checkIn && <p className="mt-2 text-sm text-stone-600">Check-in completat. Sosire estimată: {shortTime(checkIn.estimatedArrivalTime)}{checkIn.vehiclePlate ? ` · Număr auto: ${checkIn.vehiclePlate}` : ""}</p>}
    {allowed && <form className="mt-4 grid gap-3 sm:grid-cols-2" onSubmit={submit}>
      <label className="field"><span>Ora estimată de sosire</span>
        <input type="time" value={arrival} onChange={(event) => setArrival(event.target.value)} required /></label>
      <label className="field"><span>Număr de înmatriculare (opțional)</span>
        <input value={plate} maxLength={16} pattern="[A-Za-z0-9 \-]{0,16}" onChange={(event) => setPlate(event.target.value)} /></label>
      {houseRules && <div className="sm:col-span-2"><p className="text-sm font-bold">Reguli ale casei</p>
        <p className="mt-1 whitespace-pre-wrap text-sm leading-6 text-stone-600">{houseRules}</p></div>}
      <label className="flex items-start gap-2 text-sm sm:col-span-2">
        <input type="checkbox" checked={accepted} onChange={(event) => setAccepted(event.target.checked)} required />
        <span>Am citit și accept regulile casei.</span></label>
      <p className="text-xs text-stone-500 sm:col-span-2">Păstrăm doar ora estimată și, dacă o completezi, numărul auto. Datele se șterg odată cu anonimizarea rezervării.</p>
      <button className="button button-secondary sm:col-span-2" disabled={loading}>{loading ? "Se trimite…" : checkIn ? "Actualizează check-in-ul" : "Trimite check-in-ul"}</button>
    </form>}
    {sent && <p role="status" className="notice mt-3">Check-in-ul a fost salvat.</p>}
    {error && <p role="alert" className="error mt-3">{error}</p>}
  </div>;
}
