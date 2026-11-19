"use client";

import { FormEvent, useEffect, useState } from "react";
import { paymentStatusLabel } from "../../lib/payment-status";
import type { OwnerCalendarReservation } from "../../lib/use-owner-calendar-data";

type Request = <T,>(path: string, init?: RequestInit) => Promise<T>;
type PaymentRow = { amount: number; method: string; receivedAt: string };

const statusStyles: Record<string, string> = {
  NOT_RECORDED: "bg-stone-100 text-stone-700",
  PENDING: "bg-stone-100 text-stone-700",
  PARTIAL: "bg-amber-100 text-amber-900",
  DEPOSIT_PAID: "bg-sky-100 text-sky-900",
  PAID: "bg-emerald-100 text-emerald-800",
};

//the datetime-local input needs the local time without seconds
export function toLocalInput(iso?: string | null) {
  if (!iso) return "";
  const date = new Date(iso);
  const part = (value: number) => String(value).padStart(2, "0");
  return `${date.getFullYear()}-${part(date.getMonth() + 1)}-${part(date.getDate())}T${part(date.getHours())}:${part(date.getMinutes())}`;
}

function toInstant(value: string) {
  return value ? new Date(value).toISOString() : null;
}

export function PaymentPanel({ reservation, request, onChanged }: { reservation: OwnerCalendarReservation; request: Request; onChanged: () => Promise<void> }) {
  const [amount, setAmount] = useState("");
  const [method, setMethod] = useState("CASH");
  const [note, setNote] = useState("");
  const [payments, setPayments] = useState<PaymentRow[]>([]);
  const [deposit, setDeposit] = useState(reservation.depositAmount == null ? "" : String(reservation.depositAmount));
  const [depositDue, setDepositDue] = useState(toLocalInput(reservation.depositDueAt));
  const [balanceDue, setBalanceDue] = useState(toLocalInput(reservation.balanceDueAt));
  const [error, setError] = useState("");
  const [saved, setSaved] = useState(false);
  const path = `reservations/${reservation.id}/payments`;

  useEffect(() => { void request<PaymentRow[]>(path).then(setPayments).catch((e) => setError(e.message)); }, [request, path]);

  async function record(event: FormEvent) {
    event.preventDefault(); setError("");
    try {
      await request(path, { method: "POST", body: JSON.stringify({ amount: Number(amount), method, receivedAt: new Date().toISOString(), note }) });
      setAmount(""); setPayments(await request<PaymentRow[]>(path)); await onChanged();
    } catch (reason) { setError(reason instanceof Error ? reason.message : "Înregistrarea nu a reușit."); }
  }

  async function saveTerms(event: FormEvent) {
    event.preventDefault(); setError(""); setSaved(false);
    try {
      await request(`${path}/terms`, { method: "PUT", body: JSON.stringify({ depositAmount: deposit === "" ? null : Number(deposit), depositDueAt: toInstant(depositDue), balanceDueAt: toInstant(balanceDue) }) });
      setSaved(true); await onChanged();
    } catch (reason) { setError(reason instanceof Error ? reason.message : "Salvarea nu a reușit."); }
  }

  const hasPrice = reservation.totalPrice != null;
  return <div className="rounded-xl border border-stone-200 p-4">
    <div className="mb-3 flex flex-wrap items-center gap-2">
      <strong>{reservation.guestName}</strong>
      <span className="text-sm text-stone-500">{reservation.cabinName}</span>
      <span className={`rounded-full px-2 py-0.5 text-xs font-bold ${statusStyles[reservation.paymentStatus] ?? statusStyles.NOT_RECORDED}`}>{paymentStatusLabel(reservation.paymentStatus)}</span>
      {reservation.paymentOverdue && <span className="rounded-full bg-red-100 px-2 py-0.5 text-xs font-bold text-red-800">Plată restantă</span>}
      {reservation.depositOverdue && <span className="text-xs text-red-800">Avans restant</span>}
      {reservation.balanceOverdue && <span className="text-xs text-red-800">Sold restant</span>}
    </div>
    <form className="grid gap-2 sm:grid-cols-4" onSubmit={saveTerms}>
      <label className="field"><span>Avans</span><input type="number" min="0" max={reservation.totalPrice ?? undefined} step="0.01" value={deposit} disabled={!hasPrice} onChange={(e) => setDeposit(e.target.value)} /></label>
      <label className="field"><span>Scadență avans</span><input type="datetime-local" value={depositDue} onChange={(e) => setDepositDue(e.target.value)} /></label>
      <label className="field"><span>Scadență sold</span><input type="datetime-local" value={balanceDue} onChange={(e) => setBalanceDue(e.target.value)} /></label>
      <button className="button button-secondary self-end">Salvează termenii</button>
    </form>
    {!hasPrice && <p className="mt-1 text-xs text-stone-500">Avansul poate fi setat după calcularea prețului.</p>}
    {saved && <p className="mt-1 text-sm text-emerald-800">Termenii de plată au fost salvați.</p>}
    <form className="mt-3 grid gap-2 sm:grid-cols-4" onSubmit={record}>
      <label className="field"><span>Sumă</span><input type="number" min="0.01" step="0.01" value={amount} onChange={(e) => setAmount(e.target.value)} required /></label>
      <label className="field"><span>Metodă</span><select value={method} onChange={(e) => setMethod(e.target.value)}><option value="CASH">Numerar</option><option value="BANK_TRANSFER">Transfer bancar</option><option value="REVOLUT">Revolut</option></select></label>
      <label className="field"><span>Notă</span><input value={note} onChange={(e) => setNote(e.target.value)} maxLength={500} /></label>
      <button className="button self-end">Înregistrează plata</button>
    </form>
    {error && <p className="mt-2 text-sm text-red-700">{error}</p>}
    <div className="mt-2 text-sm text-stone-600">{payments.length ? payments.map((p) => `${p.amount} ${p.method} · ${new Date(p.receivedAt).toLocaleString("ro-RO")}`).join("; ") : "Nicio încasare înregistrată."}</div>
  </div>;
}
