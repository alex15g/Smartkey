"use client";

import { useState } from "react";
import { DEFAULT_LOCALE, hasMessage, translate, type Locale } from "../../lib/i18n";
import { formatDateTime } from "../../lib/booking";
import { useLocale, useT } from "../../lib/i18n/context";

type Request = <T,>(path: string, init?: RequestInit) => Promise<T>;
type HistoryRow = { id: string; action: string; createdAt: string; detail?: string | null };

//an unknown action keeps its code
export function actionLabel(action: string, locale: Locale = DEFAULT_LOCALE) {
  const key = `owner.hi.action.${action}`;
  return hasMessage(key) ? translate(locale, key) : action;
}

export function ReservationHistoryPanel({ reservationId, request }: { reservationId: string; request: Request }) {
  const t = useT();
  const locale = useLocale();
  const [rows, setRows] = useState<HistoryRow[] | null>(null);
  const [error, setError] = useState("");

  async function load() {
    setError("");
    try { setRows(await request<HistoryRow[]>(`reservations/${reservationId}/history?limit=100`)); }
    catch (reason) { setError(reason instanceof Error ? reason.message : t("owner.hi.loadFailed")); }
  }

  return <div className="sm:col-span-2">
    <h3 className="font-bold">{t("owner.hi.title")}</h3>
    <button className="mt-2 text-sm text-emerald-800 underline" onClick={() => void load()}>{t("owner.hi.load")}</button>
    {error && <p className="mt-2 text-sm text-red-700">{error}</p>}
    {rows && (rows.length === 0
      ? <p className="mt-2 text-sm text-stone-600">{t("owner.hi.none")}</p>
      : <ul className="mt-2 grid gap-1 text-sm">{rows.map((row) => <li key={row.id}><span className="text-stone-500">{formatDateTime(row.createdAt, locale)}</span> · <strong>{actionLabel(row.action, locale)}</strong>{row.detail ? <span className="text-stone-600"> · {row.detail}</span> : null}</li>)}</ul>)}
  </div>;
}
