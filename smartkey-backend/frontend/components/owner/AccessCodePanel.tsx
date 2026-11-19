"use client";

import { useCallback, useEffect, useState } from "react";

type PhaseState = "NONE" | "ACTIVE" | "USED" | "EXPIRED";
export type AccessCodeState = {
  issued: boolean; validPair: boolean; issuedAt: string | null; arrival: PhaseState; departure: PhaseState;
  arrivalFrom: string | null; arrivalUntil: string | null; departureFrom: string | null; departureUntil: string | null;
};
//the only place where the plain pins exist, they are never stored outside this component state
type IssuedCodes = {
  arrivalCode: string | null; departureCode: string; arrivalFrom: string; arrivalUntil: string;
  departureFrom: string; departureUntil: string;
};
type Request = <T,>(path: string, init?: RequestInit) => Promise<T>;

const phaseLabels: Record<PhaseState, string> = {
  NONE: "fără cod", ACTIVE: "activ", USED: "folosit", EXPIRED: "expirat",
};

function formatDate(value: string | null) {
  return value ? new Date(value).toLocaleString("ro-RO") : "—";
}

export function AccessCodePanel({ reservationId, status, request }: { reservationId: string; status: string; request: Request }) {
  const [state, setState] = useState<AccessCodeState | null>(null);
  const [issued, setIssued] = useState<IssuedCodes | null>(null);
  const [confirming, setConfirming] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const path = `reservations/${reservationId}/access-code`;

  const loadState = useCallback(() => request<AccessCodeState>(path).then(setState), [request, path]);
  useEffect(() => {
    let active = true;
    request<AccessCodeState>(path).then((value) => { if (active) setState(value); })
      .catch((e) => { if (active) setError(e instanceof Error ? e.message : "Starea PIN-urilor nu s-a putut încărca."); });
    return () => { active = false; };
  }, [request, path]);

  async function issue() {
    setBusy(true); setError(""); setConfirming(false);
    try {
      setIssued(await request<IssuedCodes>(path, { method: "POST" }));
      //refresh only this panel, a full reload could drop the one-time pins
      await loadState();
    } catch (e) { setError(e instanceof Error ? e.message : "Emiterea PIN-urilor nu a reușit."); }
    finally { setBusy(false); }
  }

  const hasPair = state?.issued === true;
  const confirmedStay = status === "CONFIRMED";
  return <div className="rounded-xl border border-stone-200 p-4 sm:col-span-2" aria-label="PIN-uri de acces">
    <h3 className="font-bold">PIN-uri de acces</h3>
    {state && <p className="mt-1 text-sm" data-testid="access-code-state">
      {state.validPair ? "Există o pereche de PIN-uri validă." : hasPair ? "PIN-urile emise nu mai sunt toate valabile." : "Nu există PIN-uri active."}
      {hasPair && <> Sosire: {phaseLabels[state.arrival]} ({formatDate(state.arrivalFrom)} – {formatDate(state.arrivalUntil)}). Plecare: {phaseLabels[state.departure]} ({formatDate(state.departureFrom)} – {formatDate(state.departureUntil)}).</>}
    </p>}
    {error && <p className="mt-2 text-sm text-red-700" role="alert">{error}</p>}
    {!confirming && <button className="button button-secondary mt-3" disabled={busy || !state} onClick={() => hasPair ? setConfirming(true) : void issue()}>
      {hasPair ? "Reemite PIN-uri" : "Emite PIN-uri"}
    </button>}
    {confirming && <div className="mt-3 rounded-lg bg-amber-50 p-3 text-sm" role="alertdialog" aria-label="Confirmă reemiterea">
      <p>Reemiterea revocă PIN-urile active.{confirmedStay ? " Rezervarea este confirmată, deci noile PIN-uri sunt trimise și oaspetelui prin email." : ""}</p>
      <div className="mt-2 flex gap-2">
        <button className="button" disabled={busy} onClick={() => void issue()}>Confirmă reemiterea</button>
        <button className="button button-secondary" onClick={() => setConfirming(false)}>Renunță</button>
      </div>
    </div>}
    {issued && <div className="mt-3 rounded-lg bg-emerald-50 p-3 text-sm" role="status">
      <p className="font-bold">Se afișează o singură dată. Reemiterea revocă PIN-urile active anterioare.</p>
      {issued.arrivalCode && <p>PIN sosire: <strong className="font-mono text-lg" data-testid="arrival-pin">{issued.arrivalCode}</strong> ({formatDate(issued.arrivalFrom)} – {formatDate(issued.arrivalUntil)})</p>}
      <p>PIN plecare: <strong className="font-mono text-lg" data-testid="departure-pin">{issued.departureCode}</strong> ({formatDate(issued.departureFrom)} – {formatDate(issued.departureUntil)})</p>
      <button className="mt-2 text-emerald-800 underline" onClick={() => setIssued(null)}>Ascunde PIN-urile</button>
    </div>}
  </div>;
}
