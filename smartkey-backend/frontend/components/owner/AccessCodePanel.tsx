"use client";

import { useCallback, useEffect, useState } from "react";
import { intlLocale, type Locale, type MessageKey } from "../../lib/i18n";
import { useLocale, useT } from "../../lib/i18n/context";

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

function formatDate(value: string | null, locale: Locale) {
  return value ? new Date(value).toLocaleString(intlLocale(locale)) : "—";
}

export function AccessCodePanel({ reservationId, status, request }: { reservationId: string; status: string; request: Request }) {
  const t = useT();
  const locale = useLocale();
  const phase = (value: PhaseState) => t(`owner.ac.ph.${value}` as MessageKey);
  const date = (value: string | null) => formatDate(value, locale);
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
      .catch((e) => { if (active) setError(e instanceof Error ? e.message : t("owner.ac.loadFailed")); });
    return () => { active = false; };
  }, [request, path, t]);

  async function issue() {
    setBusy(true); setError(""); setConfirming(false);
    try {
      setIssued(await request<IssuedCodes>(path, { method: "POST" }));
      //refresh only this panel, a full reload could drop the one-time pins
      await loadState();
    } catch (e) { setError(e instanceof Error ? e.message : t("owner.ac.issueFailed")); }
    finally { setBusy(false); }
  }

  const hasPair = state?.issued === true;
  const confirmedStay = status === "CONFIRMED";
  return <div className="rounded-xl border border-stone-200 p-4 sm:col-span-2" aria-label={t("owner.ac.title")}>
    <h3 className="font-bold">{t("owner.ac.title")}</h3>
    {state && <p className="mt-1 text-sm" data-testid="access-code-state">
      {state.validPair ? t("owner.ac.valid") : hasPair ? t("owner.ac.partial") : t("owner.ac.none")}
      {hasPair && t("owner.ac.window", { arrival: phase(state.arrival), from: date(state.arrivalFrom), until: date(state.arrivalUntil), departure: phase(state.departure), dFrom: date(state.departureFrom), dUntil: date(state.departureUntil) })}
    </p>}
    {error && <p className="mt-2 text-sm text-red-700" role="alert">{error}</p>}
    {!confirming && <button className="button button-secondary mt-3" disabled={busy || !state} onClick={() => hasPair ? setConfirming(true) : void issue()}>
      {hasPair ? t("owner.ac.reissue") : t("owner.ac.issue")}
    </button>}
    {confirming && <div className="mt-3 rounded-lg bg-amber-50 p-3 text-sm" role="alertdialog" aria-label={t("owner.ac.confirmAria")}>
      <p>{t("owner.ac.revokes")}{confirmedStay ? t("owner.ac.emailed") : ""}</p>
      <div className="mt-2 flex gap-2">
        <button className="button" disabled={busy} onClick={() => void issue()}>{t("owner.ac.confirmAria")}</button>
        <button className="button button-secondary" onClick={() => setConfirming(false)}>{t("owner.rt.discard")}</button>
      </div>
    </div>}
    {issued && <div className="mt-3 rounded-lg bg-emerald-50 p-3 text-sm" role="status">
      <p className="font-bold">{t("owner.ac.once")}</p>
      {issued.arrivalCode && <p>{t("owner.ac.arrivalPin")} <strong className="font-mono text-lg" data-testid="arrival-pin">{issued.arrivalCode}</strong> ({date(issued.arrivalFrom)} – {date(issued.arrivalUntil)})</p>}
      <p>{t("owner.ac.departurePin")} <strong className="font-mono text-lg" data-testid="departure-pin">{issued.departureCode}</strong> ({date(issued.departureFrom)} – {date(issued.departureUntil)})</p>
      <button className="mt-2 text-emerald-800 underline" onClick={() => setIssued(null)}>{t("owner.ac.hide")}</button>
    </div>}
  </div>;
}
