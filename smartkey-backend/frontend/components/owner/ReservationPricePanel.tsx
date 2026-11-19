"use client";

import { FormEvent, useState } from "react";
import type { OwnerCalendarReservation } from "../../lib/use-owner-calendar-data";

type Request = <T,>(path: string, init?: RequestInit) => Promise<T>;

//backend messages for the price rules, shown in romanian
export function priceErrorMessage(message: string) {
  if (message.includes("below the amount already paid")) return "Prețul nu poate fi mai mic decât suma deja încasată.";
  if (message.includes("greater than the new price")) return "Prețul nu poate fi mai mic decât avansul. Reduceți mai întâi avansul.";
  if (message.includes("cannot be removed")) return "Prețul nu poate fi eliminat cât timp există avans sau plăți.";
  return message;
}

export function ReservationPricePanel({ reservation, request, onChanged }: { reservation: OwnerCalendarReservation; request: Request; onChanged: () => Promise<void> }) {
  const [price, setPrice] = useState(reservation.totalPrice == null ? "" : String(reservation.totalPrice));
  const [currency, setCurrency] = useState("RON");
  const [error, setError] = useState("");
  const [saved, setSaved] = useState(false);
  const needsCurrency = reservation.currency == null;

  async function save(event: FormEvent) {
    event.preventDefault(); setError(""); setSaved(false);
    const body: { totalPrice: number; currency?: string } = { totalPrice: Number(price) };
    if (needsCurrency) body.currency = currency.trim().toUpperCase();
    try {
      await request(`reservations/${reservation.id}/payments/price`, { method: "PUT", body: JSON.stringify(body) });
      setSaved(true); await onChanged();
    } catch (reason) { setError(reason instanceof Error ? priceErrorMessage(reason.message) : "Salvarea prețului nu a reușit."); }
  }

  return <form className="grid gap-2 sm:grid-cols-4" onSubmit={save}>
    <label className="field"><span>Preț total</span><input type="number" min="0.01" step="0.01" value={price} onChange={(e) => setPrice(e.target.value)} required /></label>
    {needsCurrency
      ? <label className="field"><span>Monedă</span><input value={currency} maxLength={3} onChange={(e) => setCurrency(e.target.value)} required /></label>
      : <p className="self-end text-sm text-stone-600">{reservation.currency}{reservation.priceManuallySet ? " · preț setat manual" : ""}</p>}
    <button className="button button-secondary self-end">Salvează prețul</button>
    {saved && <p className="text-sm text-emerald-800 sm:col-span-4">Prețul a fost salvat.</p>}
    {error && <p className="text-sm text-red-700 sm:col-span-4">{error}</p>}
  </form>;
}
