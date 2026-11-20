"use client";

import { FormEvent, useState } from "react";
import { dateInTimezone, propertyStayInstants } from "../../lib/calendar-dates";
import { checkOutNotAfterCheckIn } from "../../lib/stay-range";
import { DEFAULT_LOCALE, translate, type Locale, type MessageKey } from "../../lib/i18n";
import { useLocale, useT } from "../../lib/i18n/context";
import { OwnerField } from "./OwnerField";

export type IcalEventState = "IMPORTED" | "CONFLICT" | "LINKED" | "DATES_CHANGED" | "REMOVED";
export type IcalImportEvent = {
  id: string; cabinId: string; startAt: string; endAt: string; summary: string; conflicted: boolean;
  state: IcalEventState; linkedReservationId?: string | null; linkedGuestName?: string | null; removedAt?: string | null;
};
export type IcalLinkCandidate = {
  reservationId: string; guestName: string; checkIn: string; checkOut: string; status: string; source: string; exactMatch: boolean;
};
type StayRules = { timezone: string; checkInTime: string; checkOutTime: string };
type Request = <T,>(path: string, init?: RequestInit) => Promise<T>;

export const icalStateLabels: Record<IcalEventState, string> = {
  IMPORTED: "Importat",
  CONFLICT: "Conflict",
  LINKED: "Legat de rezervare",
  DATES_CHANGED: "Date modificate",
  REMOVED: "Eliminat din calendarul extern",
};

const stateStyles: Record<IcalEventState, string> = {
  IMPORTED: "bg-stone-100 text-stone-700",
  CONFLICT: "bg-red-100 text-red-800",
  LINKED: "bg-emerald-100 text-emerald-800",
  DATES_CHANGED: "bg-amber-100 text-amber-900",
  REMOVED: "bg-stone-200 text-stone-700",
};

//the backend answers in english, so the message is chosen from its text and the http status
export function icalErrorText(error: unknown, locale: Locale = DEFAULT_LOCALE) {
  const status = (error as { status?: number } | null)?.status;
  const detail = error instanceof Error ? error.message : "";
  const say = (key: MessageKey) => translate(locale, key);
  if (status === 404) return say("owner.ie.e.404");
  if (status === 409) {
    if (detail.includes("already linked to another reservation")) return say("owner.ie.e.linkedOther");
    if (detail.includes("already linked to another imported event")) return say("owner.ie.e.linkedEvent");
    if (detail.includes("already linked to a reservation")) return say("owner.ie.e.linkedThis");
    return say("owner.ie.e.overlap");
  }
  if (status === 422) {
    if (detail.includes("too many guests")) return say("owner.ie.e.guests");
    if (detail.includes("cabin")) return say("owner.ie.e.cabin");
    if (detail.includes("does not overlap")) return say("owner.ie.e.noOverlap");
    if (detail.includes("only an active")) return say("owner.ie.e.active");
    if (detail.includes("no longer in the external calendar")) return say("owner.ie.e.gone");
    if (detail.includes("not linked")) return say("owner.ie.e.notLinked");
    return say("owner.ie.e.rules");
  }
  if (status === 400) return say("owner.ie.e.invalid");
  return say("owner.ie.e.failed");
}

export function IcalEventsPanel({ events, cabins, stayRules, request, onChanged }: {
  events: IcalImportEvent[]; cabins: { id: string; name: string }[]; stayRules: StayRules;
  request: Request; onChanged: () => Promise<void>;
}) {
  const t = useT();
  const conflicts = events.filter((event) => event.state === "CONFLICT" || event.state === "DATES_CHANGED" || event.state === "REMOVED").length;
  return <div className="mt-5" aria-label={t("owner.ie.panelAria")}>
    <h3 className="font-bold">{t("owner.ie.title")}</h3>
    <p className="mt-1 text-sm text-stone-500">
      {t("owner.ie.hint")}
    </p>
    {conflicts > 0 && <p className="notice mt-3 text-sm">{conflicts === 1 ? t("owner.ie.attention1", { n: conflicts }) : t("owner.ie.attentionN", { n: conflicts })}</p>}
    {events.length === 0 && <p className="mt-3 text-sm text-stone-500">{t("owner.ie.none")}</p>}
    {events.map((event) => <IcalEventCard key={event.id} event={event} stayRules={stayRules} request={request}
      cabinName={cabins.find((cabin) => cabin.id === event.cabinId)?.name ?? t("owner.c.cabin")} onChanged={onChanged} />)}
  </div>;
}

function IcalEventCard({ event, cabinName, stayRules, request, onChanged }: {
  event: IcalImportEvent; cabinName: string; stayRules: StayRules; request: Request; onChanged: () => Promise<void>;
}) {
  const t = useT();
  const locale = useLocale();
  const [candidates, setCandidates] = useState<IcalLinkCandidate[] | null>(null);
  const [claiming, setClaiming] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const startDate = dateInTimezone(event.startAt, stayRules.timezone);
  const endDate = dateInTimezone(event.endAt, stayRules.timezone);
  const label = `${cabinName}: ${startDate} – ${endDate}`;
  const linked = Boolean(event.linkedReservationId);

  async function perform(action: () => Promise<unknown>) {
    setBusy(true); setError("");
    try { await action(); await onChanged(); }
    catch (e) { setError(icalErrorText(e, locale)); }
    finally { setBusy(false); }
  }

  async function findCandidates() {
    setBusy(true); setError("");
    try { setCandidates(await request<IcalLinkCandidate[]>(`ical/events/${event.id}/candidates`)); }
    catch (e) { setError(icalErrorText(e, locale)); }
    finally { setBusy(false); }
  }

  const link = (reservationId: string) => perform(() => request(`ical/events/${event.id}/link`, {
    method: "POST", body: JSON.stringify({ reservationId }),
  }));
  const unlink = () => perform(() => request(`ical/events/${event.id}/link`, { method: "DELETE" }));

  return <section className="mt-3 rounded-xl border border-stone-200 p-4" aria-label={label}>
    <div className="flex flex-wrap items-center justify-between gap-2">
      <div>
        <h4 className="font-bold">{label}</h4>
        <p className="text-sm text-stone-500">{event.summary}</p>
      </div>
      <span className={`rounded-full px-3 py-1 text-xs font-semibold ${stateStyles[event.state]}`} data-testid={`ical-state-${event.id}`}>
        {t(`owner.ie.state.${event.state}` as MessageKey)}
      </span>
    </div>
    {linked && <p className="mt-2 text-sm">{t("owner.ie.linkedTo")} <strong>{event.linkedGuestName ?? t("owner.ie.guest")}</strong>.</p>}
    {event.state === "CONFLICT" && !linked && <p className="mt-2 text-sm text-red-800">
      {t("owner.ie.conflict")}
    </p>}
    {event.state === "DATES_CHANGED" && <p className="mt-2 text-sm text-amber-900">
      {t("owner.ie.datesChanged")}
    </p>}
    {event.state === "REMOVED" && <p className="mt-2 text-sm">
      {t("owner.ie.removed")}
    </p>}
    {error && <p className="mt-2 text-sm text-red-700" role="alert">{error}</p>}
    <div className="mt-2 flex flex-wrap gap-2">
      {event.state === "DATES_CHANGED" && event.linkedReservationId && <button className="button" disabled={busy}
        onClick={() => void link(event.linkedReservationId!)}>{t("owner.ie.confirmDates")}</button>}
      {linked && <button className="button button-secondary" disabled={busy} onClick={() => void unlink()}>{t("owner.ie.unlink")}</button>}
      {!linked && event.state !== "REMOVED" && <>
        <button className="button button-secondary" disabled={busy} onClick={() => void findCandidates()}>{t("owner.ie.findMatches")}</button>
        <button className="button button-secondary" disabled={busy} onClick={() => setClaiming(!claiming)}>{t("owner.ie.claim")}</button>
      </>}
    </div>
    {candidates && !linked && <CandidateList candidates={candidates} timezone={stayRules.timezone} busy={busy} onLink={link} />}
    {claiming && !linked && <ClaimForm event={event} startDate={startDate} endDate={endDate} stayRules={stayRules}
      request={request} onDone={async () => { setClaiming(false); await onChanged(); }} />}
  </section>;
}

function CandidateList({ candidates, timezone, busy, onLink }: {
  candidates: IcalLinkCandidate[]; timezone: string; busy: boolean; onLink: (reservationId: string) => Promise<void>;
}) {
  const t = useT();
  if (candidates.length === 0) {
    return <p className="mt-3 text-sm text-stone-500">{t("owner.ie.noMatches")}</p>;
  }
  return <ul className="mt-3 grid gap-2" aria-label={t("owner.ie.matchesAria")}>
    {candidates.map((candidate) => <li key={candidate.reservationId}
      className="flex flex-wrap items-center justify-between gap-2 rounded-lg bg-stone-50 p-3 text-sm">
      <span>
        <strong>{candidate.guestName}</strong> · {dateInTimezone(candidate.checkIn, timezone)} – {dateInTimezone(candidate.checkOut, timezone)}
        {candidate.exactMatch ? t("owner.ie.exact") : t("owner.ie.partial")}
      </span>
      <button className="button" disabled={busy} onClick={() => void onLink(candidate.reservationId)}>{t("owner.ie.link")}</button>
    </li>)}
  </ul>;
}

function ClaimForm({ event, startDate, endDate, stayRules, request, onDone }: {
  event: IcalImportEvent; startDate: string; endDate: string; stayRules: StayRules;
  request: Request; onDone: () => Promise<void>;
}) {
  const t = useT();
  const locale = useLocale();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  async function submit(formEvent: FormEvent<HTMLFormElement>) {
    formEvent.preventDefault();
    const data = new FormData(formEvent.currentTarget);
    const guestName = String(data.get("claimGuestName") ?? "").trim();
    const guestEmail = String(data.get("claimGuestEmail") ?? "").trim();
    const guestCount = Number(data.get("claimGuestCount"));
    const stay = propertyStayInstants(String(data.get("claimCheckIn")), String(data.get("claimCheckOut")),
      stayRules.checkInTime, stayRules.checkOutTime, stayRules.timezone);
    //cheap checks before the request, the backend stays the source of truth
    if (!guestName || !guestEmail) { setError(t("owner.ie.needNameEmail")); return; }
    if (!Number.isInteger(guestCount) || guestCount < 1) { setError(t("owner.ie.needGuests")); return; }
    if (checkOutNotAfterCheckIn(String(data.get("claimCheckIn")), String(data.get("claimCheckOut")))) {
      setError(t("owner.ie.reversed")); return;
    }
    if (!stay) { setError(t("owner.ie.badPeriod")); return; }
    setBusy(true); setError("");
    try {
      await request(`ical/events/${event.id}/reservation`, {
        method: "POST",
        body: JSON.stringify({ cabinId: event.cabinId, guestName, guestEmail, guestCount, ...stay }),
      });
      await onDone();
    } catch (e) { setError(icalErrorText(e, locale)); }
    finally { setBusy(false); }
  }

  return <form className="mt-3 grid gap-3 sm:grid-cols-2" noValidate onSubmit={submit} aria-label={t("owner.ie.claimAria")}>
    <OwnerField name="claimGuestName" label={t("owner.ie.guestName")} maxLength={160} />
    <OwnerField name="claimGuestEmail" label={t("owner.ie.guestEmail")} type="email" maxLength={254} />
    <OwnerField name="claimGuestCount" label={t("owner.ie.guestCount")} type="number" min={1} defaultValue={2} />
    <span />
    <OwnerField name="claimCheckIn" label="Check-in" type="date" defaultValue={startDate} />
    <OwnerField name="claimCheckOut" label="Check-out" type="date" defaultValue={endDate} />
    <p className="text-xs text-stone-500 sm:col-span-2">
      {t("owner.ie.claimHint")}
    </p>
    {error && <p className="text-sm text-red-700 sm:col-span-2" role="alert">{error}</p>}
    <div className="sm:col-span-2"><button className="button" disabled={busy}>{t("owner.ie.claimSubmit")}</button></div>
  </form>;
}
