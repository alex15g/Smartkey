"use client";

import { FormEvent, useState } from "react";
import { DEFAULT_LOCALE, translate, type Locale } from "../../lib/i18n";
import { useLocale, useT } from "../../lib/i18n/context";
import type { OwnerCalendarReservation } from "../../lib/use-owner-calendar-data";

type Request = <T,>(path: string, init?: RequestInit) => Promise<T>;

//backend messages for the price rules, shown in the chosen language
export function priceErrorMessage(message: string, locale: Locale = DEFAULT_LOCALE) {
  if (message.includes("below the amount already paid")) return translate(locale, "owner.rp.below");
  if (message.includes("greater than the new price")) return translate(locale, "owner.rp.deposit");
  if (message.includes("cannot be removed")) return translate(locale, "owner.rp.removed");
  return message;
}

export function ReservationPricePanel({ reservation, request, onChanged }: { reservation: OwnerCalendarReservation; request: Request; onChanged: () => Promise<void> }) {
  const t = useT();
  const locale = useLocale();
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
    } catch (reason) { setError(reason instanceof Error ? priceErrorMessage(reason.message, locale) : t("owner.rp.saveFailed")); }
  }

  return <form className="grid gap-2 sm:grid-cols-4" onSubmit={save}>
    <label className="field"><span>{t("owner.rp.total")}</span><input type="number" min="0.01" step="0.01" value={price} onChange={(e) => setPrice(e.target.value)} required /></label>
    {needsCurrency
      ? <label className="field"><span>{t("owner.c.currency")}</span><input value={currency} maxLength={3} onChange={(e) => setCurrency(e.target.value)} required /></label>
      : <p className="self-end text-sm text-stone-600">{reservation.currency}{reservation.priceManuallySet ? t("owner.rp.manual") : ""}</p>}
    <button className="button button-secondary self-end">{t("owner.rp.save")}</button>
    {saved && <p className="text-sm text-emerald-800 sm:col-span-4">{t("owner.rp.saved")}</p>}
    {error && <p className="text-sm text-red-700 sm:col-span-4">{error}</p>}
  </form>;
}
