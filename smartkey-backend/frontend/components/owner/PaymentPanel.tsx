"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";
import { ownerDownload } from "../../lib/owner-api";
import { paymentStatusLabel } from "../../lib/payment-status";
import type { OwnerCalendarReservation } from "../../lib/use-owner-calendar-data";

type Request = <T,>(path: string, init?: RequestInit) => Promise<T>;
type PaymentRow = { amount: number; method: string; receivedAt: string };
type RefundRow = { amount: number; method: string; refundedAt: string };
type Summary = { netPaid: number; refundedTotal: number; cancellationPenaltyAmount: number | null; suggestedRefund: number | null };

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
  const [refunds, setRefunds] = useState<RefundRow[]>([]);
  const [summary, setSummary] = useState<Summary | null>(null);
  const [refundAmount, setRefundAmount] = useState("");
  const [refundMethod, setRefundMethod] = useState("BANK_TRANSFER");
  const [refundNote, setRefundNote] = useState("");
  const [penalty, setPenalty] = useState(reservation.cancellationPenaltyAmount == null ? "" : String(reservation.cancellationPenaltyAmount));
  const [penaltyNote, setPenaltyNote] = useState(reservation.cancellationPenaltyNote ?? "");
  const [error, setError] = useState("");
  const [saved, setSaved] = useState(false);
  const [penaltySaved, setPenaltySaved] = useState(false);
  const path = `reservations/${reservation.id}/payments`;
  const refundPath = `reservations/${reservation.id}/refunds`;
  const cancelled = reservation.status === "CANCELLED";

  const fetchMoney = useCallback(() => Promise.all([
    request<PaymentRow[]>(path), request<RefundRow[]>(refundPath), request<Summary>(`${path}/summary`),
  ]), [request, path, refundPath]);
  const showMoney = useCallback(([paymentRows, refundRows, money]: [PaymentRow[], RefundRow[], Summary]) => {
    setPayments(paymentRows); setRefunds(refundRows); setSummary(money);
  }, []);
  const loadMoney = useCallback(async () => showMoney(await fetchMoney()), [fetchMoney, showMoney]);

  useEffect(() => { void fetchMoney().then(showMoney).catch((e) => setError(e.message)); }, [fetchMoney, showMoney]);

  async function record(event: FormEvent) {
    event.preventDefault(); setError("");
    try {
      await request(path, { method: "POST", body: JSON.stringify({ amount: Number(amount), method, receivedAt: new Date().toISOString(), note }) });
      setAmount(""); await loadMoney(); await onChanged();
    } catch (reason) { setError(reason instanceof Error ? reason.message : "Înregistrarea nu a reușit."); }
  }

  async function refund(event: FormEvent) {
    event.preventDefault(); setError("");
    try {
      await request(refundPath, { method: "POST", body: JSON.stringify({ amount: Number(refundAmount), method: refundMethod, refundedAt: new Date().toISOString(), note: refundNote }) });
      setRefundAmount(""); setRefundNote(""); await loadMoney(); await onChanged();
    } catch (reason) { setError(reason instanceof Error ? reason.message : "Rambursarea nu a reușit."); }
  }

  async function savePenalty(event: FormEvent) {
    event.preventDefault(); setError(""); setPenaltySaved(false);
    try {
      await request(`reservations/${reservation.id}/cancellation-penalty`, { method: "PUT", body: JSON.stringify({ amount: penalty === "" ? 0 : Number(penalty), note: penaltyNote }) });
      setPenaltySaved(true); await loadMoney(); await onChanged();
    } catch (reason) { setError(reason instanceof Error ? reason.message : "Salvarea nu a reușit."); }
  }

  async function downloadProForma() {
    setError("");
    try {
      const url = URL.createObjectURL(await ownerDownload(`reservations/${reservation.id}/pro-forma.pdf`, null));
      const link = document.createElement("a");
      link.href = url; link.download = `proforma-${reservation.id.slice(0, 8)}.pdf`; link.click();
      URL.revokeObjectURL(url);
    } catch (reason) { setError(reason instanceof Error ? reason.message : "Descărcarea nu a reușit."); }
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
    <form className="mt-3 grid gap-2 sm:grid-cols-4" onSubmit={refund}>
      <label className="field"><span>Sumă rambursare</span><input type="number" min="0.01" max={summary?.netPaid ?? undefined} step="0.01" value={refundAmount} onChange={(e) => setRefundAmount(e.target.value)} required /></label>
      <label className="field"><span>Metodă rambursare</span><select value={refundMethod} onChange={(e) => setRefundMethod(e.target.value)}><option value="BANK_TRANSFER">Transfer bancar</option><option value="CASH">Numerar</option><option value="REVOLUT">Revolut</option></select></label>
      <label className="field"><span>Notă rambursare</span><input value={refundNote} onChange={(e) => setRefundNote(e.target.value)} maxLength={500} /></label>
      <button className="button button-secondary self-end">Înregistrează rambursarea</button>
    </form>
    {cancelled && <form className="mt-3 grid gap-2 sm:grid-cols-4" onSubmit={savePenalty}>
      <label className="field"><span>Penalizare anulare</span><input type="number" min="0" max={reservation.totalPrice ?? undefined} step="0.01" value={penalty} onChange={(e) => setPenalty(e.target.value)} /></label>
      <label className="field sm:col-span-2"><span>Notă penalizare</span><input value={penaltyNote} onChange={(e) => setPenaltyNote(e.target.value)} maxLength={500} /></label>
      <button className="button button-secondary self-end">Salvează penalizarea</button>
    </form>}
    {penaltySaved && <p className="mt-1 text-sm text-emerald-800">Penalizarea a fost salvată.</p>}
    {error && <p className="mt-2 text-sm text-red-700">{error}</p>}
    {summary && <p className="mt-2 text-sm text-stone-700">Încasat net: {summary.netPaid} {reservation.currency ?? ""}{summary.refundedTotal > 0 ? ` (rambursat ${summary.refundedTotal})` : ""}{summary.suggestedRefund != null ? ` · Rambursare sugerată: ${summary.suggestedRefund} ${reservation.currency ?? ""}` : ""}</p>}
    <div className="mt-2 text-sm text-stone-600">{payments.length ? payments.map((p) => `${p.amount} ${p.method} · ${new Date(p.receivedAt).toLocaleString("ro-RO")}`).join("; ") : "Nicio încasare înregistrată."}</div>
    {refunds.length > 0 && <div className="mt-1 text-sm text-stone-600">Rambursări: {refunds.map((r) => `${r.amount} ${r.method} · ${new Date(r.refundedAt).toLocaleString("ro-RO")}`).join("; ")}</div>}
    <button type="button" className="mt-2 text-sm text-emerald-800 underline" onClick={() => void downloadProForma()}>Descarcă proforma (document informativ, nu factură)</button>
  </div>;
}
