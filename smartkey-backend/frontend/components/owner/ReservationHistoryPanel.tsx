"use client";

import { useState } from "react";

type Request = <T,>(path: string, init?: RequestInit) => Promise<T>;
type HistoryRow = { id: string; action: string; createdAt: string; detail?: string | null };

const actionLabels: Record<string, string> = {
  RESERVATION_CREATED: "Rezervare creată",
  RESERVATION_CONFIRMED: "Rezervare confirmată",
  RESERVATION_UPDATED: "Rezervare modificată",
  RESERVATION_CANCELLED: "Rezervare anulată",
  RESERVATION_REJECTED: "Rezervare refuzată",
  RESERVATION_NOTE_UPDATED: "Notă internă modificată",
  RESERVATION_PRICE_CHANGED: "Preț modificat",
  PAYMENT_RECORDED: "Plată înregistrată",
  PAYMENT_TERMS_UPDATED: "Termeni de plată modificați",
  ACCESS_CODES_REISSUED: "Coduri de acces reemise",
};

export function actionLabel(action: string) {
  return actionLabels[action] ?? action;
}

export function ReservationHistoryPanel({ reservationId, request }: { reservationId: string; request: Request }) {
  const [rows, setRows] = useState<HistoryRow[] | null>(null);
  const [error, setError] = useState("");

  async function load() {
    setError("");
    try { setRows(await request<HistoryRow[]>(`reservations/${reservationId}/history?limit=100`)); }
    catch (reason) { setError(reason instanceof Error ? reason.message : "Istoricul nu s-a putut încărca."); }
  }

  return <div className="sm:col-span-2">
    <h3 className="font-bold">Istoricul rezervării</h3>
    <button className="mt-2 text-sm text-emerald-800 underline" onClick={() => void load()}>Încarcă istoricul rezervării</button>
    {error && <p className="mt-2 text-sm text-red-700">{error}</p>}
    {rows && (rows.length === 0
      ? <p className="mt-2 text-sm text-stone-600">Nu există modificări înregistrate pentru această rezervare.</p>
      : <ul className="mt-2 grid gap-1 text-sm">{rows.map((row) => <li key={row.id}><span className="text-stone-500">{new Date(row.createdAt).toLocaleString("ro-RO")}</span> · <strong>{actionLabel(row.action)}</strong>{row.detail ? <span className="text-stone-600"> · {row.detail}</span> : null}</li>)}</ul>)}
  </div>;
}
