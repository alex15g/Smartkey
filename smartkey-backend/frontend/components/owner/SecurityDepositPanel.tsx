"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";
import { StatusBadge } from "../ui/StatusBadge";

type Request = <T,>(path: string, init?: RequestInit) => Promise<T>;
type DepositReservation = { id: string; cabinName?: string; guestName: string; checkIn: string; status: string };
export type SecurityDeposit = {
  id: string; reservationId: string; cabinName: string; guestName: string; checkInAt: string; checkOutAt: string;
  amount: number; currency: string; status: string; withheldAmount: number; ownerNote: string | null;
};

const statusLabels: Record<string, string> = {
  PENDING: "În așteptare", COLLECTED: "Încasată", RETURNED: "Returnată", PARTIALLY_WITHHELD: "Reținută parțial", WITHHELD: "Reținută integral",
};
const blockedStatuses = ["PENDING", "CANCELLED", "REJECTED"];

export function SecurityDepositPanel({ reservations, request }: { reservations: DepositReservation[]; request: Request }) {
  const [deposits, setDeposits] = useState<SecurityDeposit[]>([]);
  const [error, setError] = useState("");

  const load = useCallback(async () => {
    try { setDeposits(await request<SecurityDeposit[]>("security-deposits")); setError(""); }
    catch (reason) { setError(reason instanceof Error ? reason.message : "Garanțiile nu au putut fi încărcate."); }
  }, [request]);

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
    }) }, "Garanția nu a putut fi salvată.").then(() => form.reset());
  }

  function settle(event: FormEvent<HTMLFormElement>, deposit: SecurityDeposit) {
    event.preventDefault();
    const data = new FormData(event.currentTarget);
    const withheld = String(data.get("withheldAmount") ?? "");
    void send(`security-deposits/${deposit.id}/settle`, { method: "POST", body: JSON.stringify({
      outcome: String(data.get("outcome")), withheldAmount: withheld ? Number(withheld) : null, ownerNote: String(data.get("ownerNote") ?? ""),
    }) }, "Garanția nu a putut fi închisă.");
  }

  const eligible = reservations.filter((reservation) => !blockedStatuses.includes(reservation.status)
    && !deposits.some((deposit) => deposit.reservationId === reservation.id));
  return <section className="mt-6 grid gap-5">
    <form className="card grid gap-3 p-5 sm:grid-cols-2" onSubmit={create}>
      <h2 className="text-lg font-bold sm:col-span-2">Adaugă garanție pentru deteriorări</h2>
      <p className="notice sm:col-span-2">Garanția se urmărește manual și este separată de avansul rezervării: nu apare în plăți sau în rapoarte.</p>
      <label className="field sm:col-span-2"><span>Rezervare</span><select name="reservationId" required defaultValue="">
        <option value="" disabled>Alege…</option>
        {eligible.map((reservation) => <option key={reservation.id} value={reservation.id}>
          {reservation.cabinName ?? "Cabană"} · {reservation.guestName} · {reservation.checkIn.slice(0, 10)}</option>)}
      </select></label>
      <label className="field"><span>Sumă</span><input name="amount" type="number" min="0.01" step="0.01" required /></label>
      <label className="field"><span>Monedă</span><input name="currency" required maxLength={3} defaultValue="EUR" /></label>
      <label className="field sm:col-span-2"><span>Notă (fără date personale)</span><textarea name="ownerNote" maxLength={1000} /></label>
      <button className="button sm:col-span-2">Salvează garanția</button>
    </form>
    <article className="card p-5">
      <h2 className="text-xl font-bold">Garanții</h2>
      {error && <p role="alert" className="error mt-3">{error}</p>}
      {deposits.length === 0 && <p className="notice mt-3">Nu există garanții.</p>}
      {deposits.map((deposit) => <div key={deposit.id} className="mt-3 rounded-xl border border-stone-200 p-4">
        <strong>{deposit.cabinName} · {deposit.guestName} · {deposit.amount.toFixed(2)} {deposit.currency}</strong>
        <p className="mt-1 flex flex-wrap items-center gap-2 text-sm text-stone-600"><StatusBadge kind="deposit" status={deposit.status} label={statusLabels[deposit.status]} />
          {deposit.withheldAmount > 0 && <span>{`reținut ${deposit.withheldAmount.toFixed(2)} ${deposit.currency}`}</span>}</p>
        {deposit.ownerNote && <p className="text-sm text-stone-600">{deposit.ownerNote}</p>}
        {deposit.status === "PENDING" && <div className="mt-2 flex gap-3 text-sm">
          <button type="button" className="underline" onClick={() => void send(`security-deposits/${deposit.id}/collect`, { method: "POST" }, "Garanția nu a putut fi marcată ca încasată.")}>Marchează încasată</button>
          <button type="button" className="text-red-700 underline" onClick={() => void send(`security-deposits/${deposit.id}`, { method: "DELETE" }, "Garanția nu a putut fi ștearsă.")}>Șterge garanția</button>
        </div>}
        {deposit.status === "COLLECTED" && <form className="mt-3 grid gap-3 sm:grid-cols-4" onSubmit={(event) => settle(event, deposit)}>
          <label className="field"><span>Rezultat</span><select name="outcome" defaultValue="RETURNED">
            <option value="RETURNED">Returnată</option><option value="PARTIALLY_WITHHELD">Reținută parțial</option><option value="WITHHELD">Reținută integral</option>
          </select></label>
          <label className="field"><span>Sumă reținută (parțial)</span><input name="withheldAmount" type="number" min="0.01" step="0.01" /></label>
          <label className="field"><span>Notă</span><input name="ownerNote" maxLength={1000} /></label>
          <button className="button self-end">Închide garanția</button>
        </form>}
      </div>)}
    </article>
  </section>;
}
