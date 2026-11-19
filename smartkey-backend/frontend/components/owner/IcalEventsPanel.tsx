"use client";

import { FormEvent, useState } from "react";
import { dateInTimezone, propertyStayInstants } from "../../lib/calendar-dates";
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
export function icalErrorText(error: unknown) {
  const status = (error as { status?: number } | null)?.status;
  const detail = error instanceof Error ? error.message : "";
  if (status === 404) return "Evenimentul sau rezervarea nu a fost găsită.";
  if (status === 409) {
    if (detail.includes("already linked to another reservation")) return "Evenimentul este deja legat de altă rezervare.";
    if (detail.includes("already linked to another imported event")) return "Rezervarea este deja legată de alt eveniment importat.";
    if (detail.includes("already linked to a reservation")) return "Evenimentul este deja legat de o rezervare.";
    return "Perioada se suprapune cu o altă rezervare sau blocare.";
  }
  if (status === 422) {
    if (detail.includes("too many guests")) return "Prea mulți oaspeți pentru această cabană.";
    if (detail.includes("cabin")) return "Rezervarea trebuie să fie în aceeași cabană cu evenimentul importat.";
    if (detail.includes("does not overlap")) return "Perioada rezervării nu se suprapune cu evenimentul importat.";
    if (detail.includes("only an active")) return "Doar o rezervare activă poate fi legată.";
    if (detail.includes("no longer in the external calendar")) return "Evenimentul nu mai există în calendarul extern.";
    if (detail.includes("not linked")) return "Evenimentul nu este legat de nicio rezervare.";
    return "Operațiunea nu respectă regulile rezervărilor.";
  }
  if (status === 400) return "Datele introduse nu sunt valide.";
  return "Operațiunea nu a reușit.";
}

export function IcalEventsPanel({ events, cabins, stayRules, request, onChanged }: {
  events: IcalImportEvent[]; cabins: { id: string; name: string }[]; stayRules: StayRules;
  request: Request; onChanged: () => Promise<void>;
}) {
  const conflicts = events.filter((event) => event.state === "CONFLICT" || event.state === "DATES_CHANGED" || event.state === "REMOVED").length;
  return <div className="mt-5" aria-label="Evenimente importate">
    <h3 className="font-bold">Conflicte și evenimente importate</h3>
    <p className="mt-1 text-sm text-stone-500">
      Un eveniment importat și o rezervare sunt tratate ca aceeași rezervare doar după ce le legi explicit.
    </p>
    {conflicts > 0 && <p className="notice mt-3 text-sm">{conflicts} {conflicts === 1 ? "eveniment necesită" : "evenimente necesită"} atenție.</p>}
    {events.length === 0 && <p className="mt-3 text-sm text-stone-500">Nu există evenimente importate în interval.</p>}
    {events.map((event) => <IcalEventCard key={event.id} event={event} stayRules={stayRules} request={request}
      cabinName={cabins.find((cabin) => cabin.id === event.cabinId)?.name ?? "Cabană"} onChanged={onChanged} />)}
  </div>;
}

function IcalEventCard({ event, cabinName, stayRules, request, onChanged }: {
  event: IcalImportEvent; cabinName: string; stayRules: StayRules; request: Request; onChanged: () => Promise<void>;
}) {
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
    catch (e) { setError(icalErrorText(e)); }
    finally { setBusy(false); }
  }

  async function findCandidates() {
    setBusy(true); setError("");
    try { setCandidates(await request<IcalLinkCandidate[]>(`ical/events/${event.id}/candidates`)); }
    catch (e) { setError(icalErrorText(e)); }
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
        {icalStateLabels[event.state]}
      </span>
    </div>
    {linked && <p className="mt-2 text-sm">Legat de rezervarea lui <strong>{event.linkedGuestName ?? "oaspete"}</strong>.</p>}
    {event.state === "CONFLICT" && !linked && <p className="mt-2 text-sm text-red-800">
      Se suprapune cu o rezervare sau o blocare. Dacă este aceeași rezervare, leag-o; altfel rezolvă suprapunerea.
    </p>}
    {event.state === "DATES_CHANGED" && <p className="mt-2 text-sm text-amber-900">
      Datele din calendarul extern s-au schimbat. Rezervarea nu a fost modificată; verifică-o și confirmă noile date.
    </p>}
    {event.state === "REMOVED" && <p className="mt-2 text-sm">
      Evenimentul nu mai apare în calendarul extern. Rezervarea legată a rămas neschimbată.
    </p>}
    {error && <p className="mt-2 text-sm text-red-700" role="alert">{error}</p>}
    <div className="mt-2 flex flex-wrap gap-2">
      {event.state === "DATES_CHANGED" && event.linkedReservationId && <button className="button" disabled={busy}
        onClick={() => void link(event.linkedReservationId!)}>Confirmă noile date</button>}
      {linked && <button className="button button-secondary" disabled={busy} onClick={() => void unlink()}>Dezleagă</button>}
      {!linked && event.state !== "REMOVED" && <>
        <button className="button button-secondary" disabled={busy} onClick={() => void findCandidates()}>Caută rezervări potrivite</button>
        <button className="button button-secondary" disabled={busy} onClick={() => setClaiming(!claiming)}>Creează rezervare din eveniment</button>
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
  if (candidates.length === 0) {
    return <p className="mt-3 text-sm text-stone-500">Nu există rezervări active care se suprapun cu acest eveniment.</p>;
  }
  return <ul className="mt-3 grid gap-2" aria-label="Rezervări potrivite">
    {candidates.map((candidate) => <li key={candidate.reservationId}
      className="flex flex-wrap items-center justify-between gap-2 rounded-lg bg-stone-50 p-3 text-sm">
      <span>
        <strong>{candidate.guestName}</strong> · {dateInTimezone(candidate.checkIn, timezone)} – {dateInTimezone(candidate.checkOut, timezone)}
        {candidate.exactMatch ? " · potrivire exactă" : " · suprapunere parțială"}
      </span>
      <button className="button" disabled={busy} onClick={() => void onLink(candidate.reservationId)}>Leagă</button>
    </li>)}
  </ul>;
}

function ClaimForm({ event, startDate, endDate, stayRules, request, onDone }: {
  event: IcalImportEvent; startDate: string; endDate: string; stayRules: StayRules;
  request: Request; onDone: () => Promise<void>;
}) {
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
    if (!guestName || !guestEmail) { setError("Completează numele și emailul oaspetelui."); return; }
    if (!Number.isInteger(guestCount) || guestCount < 1) { setError("Numărul de oaspeți trebuie să fie cel puțin 1."); return; }
    if (!stay) { setError("Alege o perioadă validă."); return; }
    setBusy(true); setError("");
    try {
      await request(`ical/events/${event.id}/reservation`, {
        method: "POST",
        body: JSON.stringify({ cabinId: event.cabinId, guestName, guestEmail, guestCount, ...stay }),
      });
      await onDone();
    } catch (e) { setError(icalErrorText(e)); }
    finally { setBusy(false); }
  }

  return <form className="mt-3 grid gap-3 sm:grid-cols-2" noValidate onSubmit={submit} aria-label="Rezervare din eveniment importat">
    <OwnerField name="claimGuestName" label="Nume oaspete" maxLength={160} />
    <OwnerField name="claimGuestEmail" label="Email oaspete" type="email" maxLength={254} />
    <OwnerField name="claimGuestCount" label="Număr oaspeți" type="number" min={1} defaultValue={2} />
    <span />
    <OwnerField name="claimCheckIn" label="Check-in" type="date" defaultValue={startDate} />
    <OwnerField name="claimCheckOut" label="Check-out" type="date" defaultValue={endDate} />
    <p className="text-xs text-stone-500 sm:col-span-2">
      Rezervarea va fi legată de acest eveniment, deci nu va apărea ca dublură sau conflict.
    </p>
    {error && <p className="text-sm text-red-700 sm:col-span-2" role="alert">{error}</p>}
    <div className="sm:col-span-2"><button className="button" disabled={busy}>Creează rezervarea</button></div>
  </form>;
}
