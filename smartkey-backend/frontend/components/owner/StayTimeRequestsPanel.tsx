"use client";

import { useState } from "react";
import { DEFAULT_LOCALE, intlLocale, translate, type Locale } from "../../lib/i18n";
import { useLocale, useT } from "../../lib/i18n/context";

export type StayTimeRequest = {
  id: string; reservationId: string; kind: "EARLY_CHECK_IN" | "LATE_CHECK_OUT"; status: string;
  requestedAt: string; originalAt: string; guestNote: string | null; decisionReason: string | null;
  cabinName: string; guestName: string; checkIn: string; checkOut: string; neighbourAt: string | null; conflict: boolean;
};
type Request = <T,>(path: string, init?: RequestInit) => Promise<T>;

//backend messages for the decision rules, shown in the chosen language
export function stayTimeDecisionError(message: string, locale: Locale = DEFAULT_LOCALE) {
  if (message.includes("already booked")) return translate(locale, "owner.sr.booked");
  if (message.includes("already decided")) return translate(locale, "owner.sr.decided");
  if (message.includes("no longer")) return translate(locale, "owner.sr.noLonger");
  return message;
}

function when(value: string, locale: Locale) {
  return new Date(value).toLocaleString(intlLocale(locale), { dateStyle: "short", timeStyle: "short" });
}

export function StayTimeRequestsPanel({ requests, request, onChanged, onError, empty }: {
  requests: StayTimeRequest[]; request: Request; onChanged: () => Promise<void>; onError?: (message: string) => void; empty?: string;
}) {
  const t = useT();
  const locale = useLocale();
  const [reasons, setReasons] = useState<Record<string, string>>({});
  const [error, setError] = useState("");

  async function decide(item: StayTimeRequest, action: "approve" | "reject") {
    setError("");
    try {
      await request(`reservations/${item.reservationId}/stay-time-requests/${item.id}/${action}`, {
        method: "POST", body: action === "reject" ? JSON.stringify({ reason: (reasons[item.id] ?? "").trim() }) : undefined,
      });
      await onChanged();
    } catch (reason) {
      const message = reason instanceof Error ? stayTimeDecisionError(reason.message, locale) : t("owner.failed");
      setError(message); onError?.(message);
    }
  }

  if (!requests.length) return empty ? <p className="notice text-sm">{empty}</p> : null;
  return <div className="grid gap-3">
    {requests.map((item) => {
      const early = item.kind === "EARLY_CHECK_IN";
      const reason = reasons[item.id] ?? "";
      return <article key={item.id} className="rounded-xl border border-stone-200 p-4 text-sm">
        <p className="font-bold">{t(`owner.sr.kind.${item.kind}`)} · {item.guestName} · {item.cabinName}</p>
        <p className="mt-1">{t("owner.sr.current", { kind: early ? "Check-in" : "Check-out", at: when(early ? item.checkIn : item.checkOut, locale) })} <strong>{when(item.requestedAt, locale)}</strong></p>
        {item.guestNote && <p className="mt-1 text-stone-600">{t("owner.sr.guestNote", { note: item.guestNote })}</p>}
        {item.neighbourAt && <p className="mt-1 text-stone-600">{early ? t("owner.sr.prevCheckout") : t("owner.sr.nextArrival")}: {when(item.neighbourAt, locale)}</p>}
        {item.conflict && <p role="alert" className="error mt-2">{t("owner.sr.conflict")}</p>}
        <div className="mt-3 flex flex-wrap items-end gap-2">
          <button className="button" disabled={item.conflict} onClick={() => void decide(item, "approve")}>{t("owner.sr.approve")}</button>
          <input aria-label={t("owner.sr.reasonAria", { id: item.id })} className="min-w-0 flex-1 rounded-lg border p-2" value={reason} placeholder={t("owner.rc.rejectPh")}
            onChange={(event) => setReasons((current) => ({ ...current, [item.id]: event.target.value }))} />
          <button className="button button-secondary" disabled={!reason.trim()} onClick={() => void decide(item, "reject")}>{t("owner.rc.reject")}</button>
        </div>
      </article>;
    })}
    {error && <p role="alert" className="error">{error}</p>}
  </div>;
}
