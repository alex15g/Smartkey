"use client";

import { useRouter } from "next/navigation";
import { FormEvent, useState } from "react";
import { requestGuestStayTime } from "@/lib/api/client";
import type { GuestStayTimeRequest } from "@/lib/api/types";

const kindLabels = { EARLY_CHECK_IN: "Check-in mai devreme", LATE_CHECK_OUT: "Check-out mai târziu" } as const;
const statusLabels = { PENDING: "În așteptarea proprietarului", APPROVED: "Aprobată", REJECTED: "Refuzată" } as const;

//backend messages for the stay time rules, shown in romanian
export function stayTimeErrorMessage(message: string) {
  if (message.includes("too far")) return "Ora cerută este prea departe de ora standard.";
  if (message.includes("before the standard check-in")) return "Ora de sosire trebuie să fie înainte de ora standard de check-in.";
  if (message.includes("after the standard check-out")) return "Ora de plecare trebuie să fie după ora standard de check-out.";
  if (message.includes("already waiting")) return "Ai deja o cerere de acest tip în așteptare.";
  if (message.includes("not possible")) return "Această cerere nu mai este posibilă pentru rezervarea ta.";
  return message;
}

function formatTime(value: string, timeZone: string) {
  return new Intl.DateTimeFormat("ro-RO", { dateStyle: "medium", timeStyle: "short", timeZone }).format(new Date(value));
}

export function GuestStayTimeRequests({ token, timezone, earlyAllowed, lateAllowed, requests }: {
  token: string; timezone: string; earlyAllowed: boolean; lateAllowed: boolean; requests: GuestStayTimeRequest[];
}) {
  const router = useRouter();
  const kinds = [...(earlyAllowed ? ["EARLY_CHECK_IN"] : []), ...(lateAllowed ? ["LATE_CHECK_OUT"] : [])] as (keyof typeof kindLabels)[];
  const [kind, setKind] = useState<string>("");
  const [time, setTime] = useState("");
  const [note, setNote] = useState("");
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");
  const [sent, setSent] = useState(false);
  const selectedKind = kinds.includes(kind as keyof typeof kindLabels) ? kind : kinds[0];

  async function submit(event: FormEvent) {
    event.preventDefault();
    setLoading(true); setError(""); setSent(false);
    try {
      await requestGuestStayTime(token, { kind: selectedKind, time, note: note.trim() || undefined });
      setSent(true); setTime(""); setNote("");
      router.refresh();
    } catch (caught) {
      setError(caught instanceof Error ? stayTimeErrorMessage(caught.message) : "Cererea nu a putut fi trimisă.");
    } finally { setLoading(false); }
  }

  if (!kinds.length && !requests.length) return null;
  return <div className="mt-6 border-t border-stone-200 pt-5">
    <h3 className="font-bold">Check-in mai devreme sau check-out mai târziu</h3>
    {requests.length > 0 && <ul className="mt-3 grid gap-2 text-sm">
      {requests.map((item, index) => <li key={`${item.kind}-${item.requestedAt}-${index}`} className="rounded-lg bg-stone-50 p-3">
        <strong>{kindLabels[item.kind]}</strong> · {formatTime(item.requestedAt, timezone)} · {statusLabels[item.status]}
        {item.decisionReason && <span className="block text-stone-600">Motiv: {item.decisionReason}</span>}
      </li>)}
    </ul>}
    {kinds.length > 0 && <form className="mt-4 grid gap-3 sm:grid-cols-2" onSubmit={submit}>
      <label className="field"><span>Tip cerere</span>
        <select value={selectedKind} onChange={(event) => setKind(event.target.value)}>
          {kinds.map((item) => <option key={item} value={item}>{kindLabels[item]}</option>)}
        </select></label>
      <label className="field"><span>Ora dorită</span>
        <input type="time" value={time} onChange={(event) => setTime(event.target.value)} required /></label>
      <label className="field sm:col-span-2"><span>Mențiune (opțional)</span>
        <textarea value={note} maxLength={500} onChange={(event) => setNote(event.target.value)} /></label>
      <p className="text-xs text-stone-500 sm:col-span-2">Proprietarul decide. Un eventual supliment se stabilește direct cu el. Ora este în fusul orar al proprietății ({timezone}).</p>
      <button className="button button-secondary sm:col-span-2" disabled={loading}>{loading ? "Se trimite…" : "Trimite cererea"}</button>
    </form>}
    {sent && <p role="status" className="notice mt-3">Cererea a fost trimisă proprietarului.</p>}
    {error && <p role="alert" className="error mt-3">{error}</p>}
  </div>;
}
