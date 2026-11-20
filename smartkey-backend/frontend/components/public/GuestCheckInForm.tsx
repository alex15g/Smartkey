"use client";

import { useRouter } from "next/navigation";
import { FormEvent, useState } from "react";
import { submitGuestCheckIn } from "@/lib/api/client";
import type { GuestCheckIn } from "@/lib/api/types";
import { DEFAULT_LOCALE, translate, type Locale } from "@/lib/i18n";
import { useLocale, useT } from "@/lib/i18n/context";
import { hourOptions, shortTime } from "@/lib/time-options";

//backend messages for the online check-in, shown in the chosen language
export function checkInErrorMessage(message: string, locale: Locale = DEFAULT_LOCALE) {
  if (message.includes("not possible")) return translate(locale, "checkin.unavailable");
  return message;
}

export function GuestCheckInForm({ token, allowed, houseRules, checkIn }: {
  token: string; allowed: boolean; houseRules: string | null; checkIn: GuestCheckIn | null;
}) {
  const router = useRouter();
  const t = useT();
  const locale = useLocale();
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
      setError(caught instanceof Error ? checkInErrorMessage(caught.message, locale) : t("checkin.failed"));
    } finally { setLoading(false); }
  }

  if (!allowed && !checkIn) return null;
  return <div className="mt-6 border-t border-stone-200 pt-5">
    <h3 className="font-bold">{t("checkin.title")}</h3>
    {checkIn && <p className="mt-2 text-sm text-stone-600">{t("checkin.done", { time: shortTime(checkIn.estimatedArrivalTime) })}{checkIn.vehiclePlate ? t("checkin.plateInfo", { plate: checkIn.vehiclePlate }) : ""}</p>}
    {allowed && <form className="mt-4 grid gap-3 sm:grid-cols-2" onSubmit={submit}>
      <label className="field"><span>{t("checkin.arrival")}</span>
        <select value={arrival} onChange={(event) => setArrival(event.target.value)} required>
          <option value="">—</option>
          {hourOptions(arrival).map((hour) => <option key={hour} value={hour}>{hour}</option>)}
        </select></label>
      <label className="field"><span>{t("checkin.plate")}</span>
        <input value={plate} maxLength={16} pattern="[A-Za-z0-9 \-]{0,16}" onChange={(event) => setPlate(event.target.value)} /></label>
      {houseRules && <div className="sm:col-span-2"><p className="text-sm font-bold">{t("checkin.rules")}</p>
        <p className="mt-1 whitespace-pre-wrap text-sm leading-6 text-stone-600">{houseRules}</p></div>}
      <label className="flex items-start gap-2 text-sm sm:col-span-2">
        <input type="checkbox" checked={accepted} onChange={(event) => setAccepted(event.target.checked)} required />
        <span>{t("checkin.accept")}</span></label>
      <p className="text-xs text-stone-500 sm:col-span-2">{t("checkin.privacy")}</p>
      <button className="button button-secondary sm:col-span-2" disabled={loading}>{loading ? t("checkin.sending") : checkIn ? t("checkin.update") : t("checkin.submit")}</button>
    </form>}
    {sent && <p role="status" className="notice mt-3">{t("checkin.saved")}</p>}
    {error && <p role="alert" className="error mt-3">{error}</p>}
  </div>;
}
