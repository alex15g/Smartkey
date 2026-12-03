"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";
import { hasMessage, type MessageKey } from "../../lib/i18n";
import { useT } from "../../lib/i18n/context";
import { StatusBadge } from "../ui/StatusBadge";

type Request = <T,>(path: string, init?: RequestInit) => Promise<T>;
type DepositReservation = { id: string; cabinName?: string; guestName: string; checkIn: string; status: string };
export type SecurityDeposit = {
  id: string; reservationId: string; cabinName: string; guestName: string; checkInAt: string; checkOutAt: string;
  amount: number; currency: string; status: string; withheldAmount: number; ownerNote: string | null;
};

const blockedStatuses = ["PENDING", "CANCELLED", "REJECTED", "NO_SHOW"];

export function SecurityDepositPanel({ reservations, request }: { reservations: DepositReservation[]; request: Request }) {
  const t = useT();
  const [deposits, setDeposits] = useState<SecurityDeposit[]>([]);
  const [error, setError] = useState("");

  const load = useCallback(async () => {
    try { setDeposits(await request<SecurityDeposit[]>("security-deposits")); setError(""); }
    catch (reason) { setError(reason instanceof Error ? reason.message : t("owner.sd.loadFailed")); }
  }, [request, t]);

  useEffect(() => {
    const timer = window.setTimeout(() => { void load(); }, 0);
    return () => window.clearTimeout(timer);
  }, [load]);

  async function send(path: string, init: RequestInit, fallback: string) {
    try { await request(path, init); setError(""); await load(); }
    catch (reason) { setError(reason instanceof Error ? reason.message : fallback); }
  }

  function create(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    const data = new FormData(form);
    void send("security-deposits", { method: "POST", body: JSON.stringify({
      reservationId: String(data.get("reservationId")), amount: Number(data.get("amount")),
      currency: String(data.get("currency")).toUpperCase(), ownerNote: String(data.get("ownerNote") ?? ""),
    }) }, t("owner.sd.saveFailed")).then(() => form.reset());
  }

  function settle(event: FormEvent<HTMLFormElement>, deposit: SecurityDeposit) {
    event.preventDefault();
    const data = new FormData(event.currentTarget);
    const withheld = String(data.get("withheldAmount") ?? "");
    void send(`security-deposits/${deposit.id}/settle`, { method: "POST", body: JSON.stringify({
      outcome: String(data.get("outcome")), withheldAmount: withheld ? Number(withheld) : null, ownerNote: String(data.get("ownerNote") ?? ""),
    }) }, t("owner.sd.settleFailed"));
  }

  const eligible = reservations.filter((reservation) => !blockedStatuses.includes(reservation.status)
    && !deposits.some((deposit) => deposit.reservationId === reservation.id));
  return <section className="mt-6 grid gap-5">
    <form className="card grid gap-3 p-5 sm:grid-cols-2" onSubmit={create}>
      <h2 className="text-lg font-bold sm:col-span-2">{t("owner.sd.add")}</h2>
      <p className="notice sm:col-span-2">{t("owner.sd.hint")}</p>
      <label className="field sm:col-span-2"><span>{t("owner.sd.reservation")}</span><select name="reservationId" required defaultValue="">
        <option value="" disabled>{t("owner.c.choose")}</option>
        {eligible.map((reservation) => <option key={reservation.id} value={reservation.id}>
          {reservation.cabinName ?? t("owner.c.cabin")} · {reservation.guestName} · {reservation.checkIn.slice(0, 10)}</option>)}
      </select></label>
      <label className="field"><span>{t("owner.pp.amount")}</span><input name="amount" type="number" min="0.01" step="0.01" required /></label>
      <label className="field"><span>{t("owner.c.currency")}</span><input name="currency" required maxLength={3} defaultValue="EUR" /></label>
      <label className="field sm:col-span-2"><span>{t("owner.sd.noteNoPersonal")}</span><textarea name="ownerNote" maxLength={1000} /></label>
      <button className="button sm:col-span-2">{t("owner.sd.save")}</button>
    </form>
    <article className="card p-5">
      <h2 className="text-xl font-bold">{t("owner.sd.title")}</h2>
      {error && <p role="alert" className="error mt-3">{error}</p>}
      {deposits.length === 0 && <p className="notice mt-3">{t("owner.sd.none")}</p>}
      {deposits.map((deposit) => <div key={deposit.id} className="mt-3 rounded-xl border border-stone-200 p-4">
        <strong>{deposit.cabinName} · {deposit.guestName} · {deposit.amount.toFixed(2)} {deposit.currency}</strong>
        <p className="mt-1 flex flex-wrap items-center gap-2 text-sm text-stone-600"><StatusBadge kind="deposit" status={deposit.status} label={hasMessage(`owner.sd.st.${deposit.status}`) ? t(`owner.sd.st.${deposit.status}` as MessageKey) : deposit.status} />
          {deposit.withheldAmount > 0 && <span>{t("owner.sd.withheld", { amount: deposit.withheldAmount.toFixed(2), currency: deposit.currency })}</span>}</p>
        {deposit.ownerNote && <p className="text-sm text-stone-600">{deposit.ownerNote}</p>}
        {deposit.status === "PENDING" && <div className="mt-2 flex gap-3 text-sm">
          <button type="button" className="underline" onClick={() => void send(`security-deposits/${deposit.id}/collect`, { method: "POST" }, t("owner.sd.collectFailed"))}>{t("owner.sd.collect")}</button>
          <button type="button" className="text-red-700 underline" onClick={() => void send(`security-deposits/${deposit.id}`, { method: "DELETE" }, t("owner.sd.deleteFailed"))}>{t("owner.sd.delete")}</button>
        </div>}
        {deposit.status === "COLLECTED" && <form className="mt-3 grid gap-3 sm:grid-cols-4" onSubmit={(event) => settle(event, deposit)}>
          <label className="field"><span>{t("owner.sd.outcome")}</span><select name="outcome" defaultValue="RETURNED">
            <option value="RETURNED">{t("owner.sd.st.RETURNED")}</option><option value="PARTIALLY_WITHHELD">{t("owner.sd.st.PARTIALLY_WITHHELD")}</option><option value="WITHHELD">{t("owner.sd.st.WITHHELD")}</option>
          </select></label>
          <label className="field"><span>{t("owner.sd.withheldAmount")}</span><input name="withheldAmount" type="number" min="0.01" step="0.01" /></label>
          <label className="field"><span>{t("owner.pp.note")}</span><input name="ownerNote" maxLength={1000} /></label>
          <button className="button self-end">{t("owner.sd.close")}</button>
        </form>}
      </div>)}
    </article>
  </section>;
}
