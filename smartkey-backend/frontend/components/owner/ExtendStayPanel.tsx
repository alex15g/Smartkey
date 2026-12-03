"use client";

import { FormEvent, useState } from "react";
import { intlLocale } from "../../lib/i18n";
import { useLocale, useT } from "../../lib/i18n/context";

type Request = <T,>(path: string, init?: RequestInit) => Promise<T>;
type ExtendResult = { reservation: { checkOut: string }; priceRecalculated: boolean };

export const MIN_EXTRA_DAYS = 1;
export const MAX_EXTRA_DAYS = 90;

//the backend answers in english, so the message is chosen from the http status
function errorKey(error: unknown) {
  const status = (error as { status?: number } | null)?.status;
  if (status === 409) return "owner.stay.e409";
  if (status === 422) return "owner.stay.e422";
  if (status === 400) return "owner.stay.e400";
  return "owner.stay.failed";
}

//moves the check-out of a stay in progress by whole days
export function ExtendStayPanel({ reservationId, request, onChanged }: { reservationId: string; request: Request; onChanged: () => Promise<void> }) {
  const t = useT();
  const locale = useLocale();
  const [days, setDays] = useState("1");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [done, setDone] = useState<{ days: number; checkOut: string; priceRecalculated: boolean } | null>(null);
  const count = Number(days);
  const valid = Number.isInteger(count) && count >= MIN_EXTRA_DAYS && count <= MAX_EXTRA_DAYS;

  async function extend(event: FormEvent) {
    event.preventDefault();
    if (!valid) return;
    setBusy(true); setError(""); setDone(null);
    try {
      const result = await request<ExtendResult>(`reservations/${reservationId}/extend`, { method: "POST", body: JSON.stringify({ days: count }) });
      setDone({ days: count, checkOut: result.reservation.checkOut, priceRecalculated: result.priceRecalculated });
      await onChanged();
    } catch (reason) { setError(t(errorKey(reason))); }
    finally { setBusy(false); }
  }

  return <section className="grid grid-cols-1 gap-3 border-t border-stone-200 pt-4">
    <h3 className="font-bold">{t("owner.stay.title")}</h3>
    <p className="text-stone-600">{t("owner.stay.hint")}</p>
    <form className="flex flex-wrap items-end gap-2" onSubmit={extend}>
      <label className="field w-32"><span>{t("owner.stay.days")}</span>
        <input type="number" min={MIN_EXTRA_DAYS} max={MAX_EXTRA_DAYS} step={1} value={days} onChange={(e) => setDays(e.target.value)} required /></label>
      <button className="button button-secondary" disabled={!valid || busy}>{t("owner.stay.submit")}</button>
    </form>
    {done && <p className="text-emerald-800" role="status">
      {t("owner.stay.done", { count: done.days, date: new Date(done.checkOut).toLocaleDateString(intlLocale(locale)) })}</p>}
    {done && !done.priceRecalculated && <p className="notice" role="status">{t("owner.stay.noRecalc")}</p>}
    {error && <p className="text-red-700" role="alert">{error}</p>}
  </section>;
}
