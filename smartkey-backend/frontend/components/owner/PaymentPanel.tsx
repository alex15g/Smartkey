"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";
import { amountText, formatDateTime } from "../../lib/booking";
import { hasMessage } from "../../lib/i18n";
import { useLocale, useT } from "../../lib/i18n/context";
import { ownerDownload } from "../../lib/owner-api";
import { paymentStatusLabel } from "../../lib/payment-status";
import { StatusBadge } from "../ui/StatusBadge";
import type { OwnerCalendarReservation } from "../../lib/use-owner-calendar-data";

type Request = <T,>(path: string, init?: RequestInit) => Promise<T>;
type PaymentRow = { amount: number; method: string; receivedAt: string };
type RefundRow = { amount: number; method: string; refundedAt: string };
type Summary = { netPaid: number; refundedTotal: number; cancellationPenaltyAmount: number | null; suggestedRefund: number | null };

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
  const t = useT();
  const locale = useLocale();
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
    } catch (reason) { setError(reason instanceof Error ? reason.message : t("owner.pp.recordFailed")); }
  }

  async function refund(event: FormEvent) {
    event.preventDefault(); setError("");
    try {
      await request(refundPath, { method: "POST", body: JSON.stringify({ amount: Number(refundAmount), method: refundMethod, refundedAt: new Date().toISOString(), note: refundNote }) });
      setRefundAmount(""); setRefundNote(""); await loadMoney(); await onChanged();
    } catch (reason) { setError(reason instanceof Error ? reason.message : t("owner.pp.refundFailed")); }
  }

  async function savePenalty(event: FormEvent) {
    event.preventDefault(); setError(""); setPenaltySaved(false);
    try {
      await request(`reservations/${reservation.id}/cancellation-penalty`, { method: "PUT", body: JSON.stringify({ amount: penalty === "" ? 0 : Number(penalty), note: penaltyNote }) });
      setPenaltySaved(true); await loadMoney(); await onChanged();
    } catch (reason) { setError(reason instanceof Error ? reason.message : t("owner.pp.saveFailed")); }
  }

  async function downloadProForma() {
    setError("");
    try {
      const url = URL.createObjectURL(await ownerDownload(`reservations/${reservation.id}/pro-forma.pdf`, null));
      const link = document.createElement("a");
      link.href = url; link.download = `proforma-${reservation.id.slice(0, 8)}.pdf`; link.click();
      URL.revokeObjectURL(url);
    } catch (reason) { setError(reason instanceof Error ? reason.message : t("owner.pp.downloadFailed")); }
  }

  async function saveTerms(event: FormEvent) {
    event.preventDefault(); setError(""); setSaved(false);
    try {
      await request(`${path}/terms`, { method: "PUT", body: JSON.stringify({ depositAmount: deposit === "" ? null : Number(deposit), depositDueAt: toInstant(depositDue), balanceDueAt: toInstant(balanceDue) }) });
      setSaved(true); await onChanged();
    } catch (reason) { setError(reason instanceof Error ? reason.message : t("owner.pp.saveFailed")); }
  }

  const hasPrice = reservation.totalPrice != null;
  const currency = reservation.currency;
  const methodText = (code: string) => { const key = `owner.pp.m.${code}`; return hasMessage(key) ? t(key) : code; };
  return <div className="rounded-xl border border-stone-200 p-4">
    <div className="mb-3 flex flex-wrap items-center gap-2">
      <strong>{reservation.guestName}</strong>
      <span className="text-sm text-stone-500">{reservation.cabinName}</span>
      <StatusBadge kind="payment" status={reservation.paymentStatus} label={paymentStatusLabel(reservation.paymentStatus, locale)} />
      {reservation.paymentOverdue && <span className="badge badge-danger">{t("owner.ov.overdue")}</span>}
      {reservation.depositOverdue && <span className="text-xs text-red-800">{t("owner.pp.depositOverdue")}</span>}
      {reservation.balanceOverdue && <span className="text-xs text-red-800">{t("owner.pp.balanceOverdue")}</span>}
    </div>
    <form className="grid gap-2 sm:grid-cols-4" onSubmit={saveTerms}>
      <label className="field"><span>{t("owner.pp.deposit")}</span><input type="number" min="0" max={reservation.totalPrice ?? undefined} step="0.01" value={deposit} disabled={!hasPrice} onChange={(e) => setDeposit(e.target.value)} /></label>
      <label className="field"><span>{t("owner.pp.depositDue")}</span><input type="datetime-local" value={depositDue} onChange={(e) => setDepositDue(e.target.value)} /></label>
      <label className="field"><span>{t("owner.pp.balanceDue")}</span><input type="datetime-local" value={balanceDue} onChange={(e) => setBalanceDue(e.target.value)} /></label>
      <button className="button button-secondary self-end">{t("owner.pp.saveTerms")}</button>
    </form>
    {!hasPrice && <p className="mt-1 text-xs text-stone-500">{t("owner.pp.noPrice")}</p>}
    {saved && <p className="mt-1 text-sm text-emerald-800">{t("owner.pp.termsSaved")}</p>}
    <form className="mt-3 grid gap-2 sm:grid-cols-4" onSubmit={record}>
      <label className="field"><span>{t("owner.pp.amount")}</span><input type="number" min="0.01" step="0.01" value={amount} onChange={(e) => setAmount(e.target.value)} required /></label>
      <label className="field"><span>{t("owner.pp.method")}</span><select value={method} onChange={(e) => setMethod(e.target.value)}><option value="CASH">{t("owner.pp.m.CASH")}</option><option value="BANK_TRANSFER">{t("owner.pp.m.BANK_TRANSFER")}</option><option value="REVOLUT">{t("owner.pp.m.REVOLUT")}</option></select></label>
      <label className="field"><span>{t("owner.pp.note")}</span><input value={note} onChange={(e) => setNote(e.target.value)} maxLength={500} /></label>
      <button className="button self-end">{t("owner.pp.record")}</button>
    </form>
    <form className="mt-3 grid gap-2 sm:grid-cols-4" onSubmit={refund}>
      <label className="field"><span>{t("owner.pp.refundAmount")}</span><input type="number" min="0.01" max={summary?.netPaid ?? undefined} step="0.01" value={refundAmount} onChange={(e) => setRefundAmount(e.target.value)} required /></label>
      <label className="field"><span>{t("owner.pp.refundMethod")}</span><select value={refundMethod} onChange={(e) => setRefundMethod(e.target.value)}><option value="BANK_TRANSFER">{t("owner.pp.m.BANK_TRANSFER")}</option><option value="CASH">{t("owner.pp.m.CASH")}</option><option value="REVOLUT">{t("owner.pp.m.REVOLUT")}</option></select></label>
      <label className="field"><span>{t("owner.pp.refundNote")}</span><input value={refundNote} onChange={(e) => setRefundNote(e.target.value)} maxLength={500} /></label>
      <button className="button button-secondary self-end">{t("owner.pp.refund")}</button>
    </form>
    {cancelled && <form className="mt-3 grid gap-2 sm:grid-cols-4" onSubmit={savePenalty}>
      <label className="field"><span>{t("owner.pp.penalty")}</span><input type="number" min="0" max={reservation.totalPrice ?? undefined} step="0.01" value={penalty} onChange={(e) => setPenalty(e.target.value)} /></label>
      <label className="field sm:col-span-2"><span>{t("owner.pp.penaltyNote")}</span><input value={penaltyNote} onChange={(e) => setPenaltyNote(e.target.value)} maxLength={500} /></label>
      <button className="button button-secondary self-end">{t("owner.pp.penaltySave")}</button>
    </form>}
    {penaltySaved && <p className="mt-1 text-sm text-emerald-800">{t("owner.pp.penaltySaved")}</p>}
    {error && <p className="mt-2 text-sm text-red-700">{error}</p>}
    {summary && <p className="mt-2 text-sm text-stone-700">{t("owner.pp.net", { net: amountText(summary.netPaid, currency, locale) })}{summary.refundedTotal > 0 ? t("owner.pp.refunded", { amount: amountText(summary.refundedTotal, currency, locale) }) : ""}{summary.suggestedRefund != null ? t("owner.pp.suggested", { amount: amountText(summary.suggestedRefund, currency, locale) }) : ""}</p>}
    <div className="mt-2 text-sm text-stone-600">{payments.length ? payments.map((p) => `${amountText(p.amount, currency, locale)} ${methodText(p.method)} · ${formatDateTime(p.receivedAt, locale)}`).join("; ") : t("owner.pp.noPayments")}</div>
    {refunds.length > 0 && <div className="mt-1 text-sm text-stone-600">{t("owner.pp.refundsLine", { list: refunds.map((r) => `${amountText(r.amount, currency, locale)} ${methodText(r.method)} · ${formatDateTime(r.refundedAt, locale)}`).join("; ") })}</div>}
    <button type="button" className="link-action" onClick={() => void downloadProForma()}>{t("owner.pp.proforma")}</button>
  </div>;
}
