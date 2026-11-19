"use client";

import { useState } from "react";

export type StayTimeRequest = {
  id: string; reservationId: string; kind: "EARLY_CHECK_IN" | "LATE_CHECK_OUT"; status: string;
  requestedAt: string; originalAt: string; guestNote: string | null; decisionReason: string | null;
  cabinName: string; guestName: string; checkIn: string; checkOut: string; neighbourAt: string | null; conflict: boolean;
};
type Request = <T,>(path: string, init?: RequestInit) => Promise<T>;

const kindLabels = { EARLY_CHECK_IN: "Check-in mai devreme", LATE_CHECK_OUT: "Check-out mai târziu" } as const;

//backend messages for the decision rules, shown in romanian
export function stayTimeDecisionError(message: string) {
  if (message.includes("already booked")) return "Perioada cerută se suprapune cu o altă rezervare sau blocare.";
  if (message.includes("already decided")) return "Cererea a fost deja tratată.";
  if (message.includes("no longer")) return "Rezervarea nu mai acceptă această cerere.";
  return message;
}

function when(value: string) {
  return new Date(value).toLocaleString("ro-RO", { dateStyle: "short", timeStyle: "short" });
}

export function StayTimeRequestsPanel({ requests, request, onChanged, onError, empty }: {
  requests: StayTimeRequest[]; request: Request; onChanged: () => Promise<void>; onError?: (message: string) => void; empty?: string;
}) {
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
      const message = reason instanceof Error ? stayTimeDecisionError(reason.message) : "Operațiunea nu a reușit.";
      setError(message); onError?.(message);
    }
  }

  if (!requests.length) return empty ? <p className="notice text-sm">{empty}</p> : null;
  return <div className="grid gap-3">
    {requests.map((item) => {
      const early = item.kind === "EARLY_CHECK_IN";
      const reason = reasons[item.id] ?? "";
      return <article key={item.id} className="rounded-xl border border-stone-200 p-4 text-sm">
        <p className="font-bold">{kindLabels[item.kind]} · {item.guestName} · {item.cabinName}</p>
        <p className="mt-1">{early ? "Check-in" : "Check-out"} actual: {when(early ? item.checkIn : item.checkOut)} → cerut: <strong>{when(item.requestedAt)}</strong></p>
        {item.guestNote && <p className="mt-1 text-stone-600">Mențiune oaspete: {item.guestNote}</p>}
        {item.neighbourAt && <p className="mt-1 text-stone-600">{early ? "Check-out-ul anterior pe cabană" : "Următoarea sosire pe cabană"}: {when(item.neighbourAt)}</p>}
        {item.conflict && <p role="alert" className="error mt-2">Perioada cerută se suprapune cu o altă rezervare sau blocare. Aprobarea va fi refuzată.</p>}
        <div className="mt-3 flex flex-wrap items-end gap-2">
          <button className="button" disabled={item.conflict} onClick={() => void decide(item, "approve")}>Aprobă</button>
          <input aria-label={`Motiv refuz ${item.id}`} className="min-w-0 flex-1 rounded-lg border p-2" value={reason} placeholder="Motiv refuz"
            onChange={(event) => setReasons((current) => ({ ...current, [item.id]: event.target.value }))} />
          <button className="button button-secondary" disabled={!reason.trim()} onClick={() => void decide(item, "reject")}>Refuză</button>
        </div>
      </article>;
    })}
    {error && <p role="alert" className="error">{error}</p>}
  </div>;
}
