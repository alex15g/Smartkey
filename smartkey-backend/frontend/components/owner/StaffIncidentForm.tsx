"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";
import { StatusBadge } from "../ui/StatusBadge";
import { incidentStatuses } from "./IncidentsPanel";

type Request = <T,>(path: string, init?: RequestInit) => Promise<T>;
type StaffIncident = { id: string; cabinName: string; title: string; description: string | null; status: string; createdAt: string };

//staff report only for cabins they clean; they cannot change the status or see contacts
export function StaffIncidentForm({ cabins, request }: { cabins: { id: string; name: string }[]; request: Request }) {
  const [incidents, setIncidents] = useState<StaffIncident[]>([]);
  const [error, setError] = useState("");

  const load = useCallback(async () => {
    try { setIncidents(await request<StaffIncident[]>("staff/incidents")); }
    catch (reason) { setError(reason instanceof Error ? reason.message : "Incidentele nu au putut fi încărcate."); }
  }, [request]);

  useEffect(() => {
    const timer = window.setTimeout(() => { void load(); }, 0);
    return () => window.clearTimeout(timer);
  }, [load]);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    const data = new FormData(form);
    try {
      await request("staff/incidents", { method: "POST", body: JSON.stringify({
        cabinId: String(data.get("cabinId")), title: String(data.get("title")), description: String(data.get("description") ?? ""),
      }) });
      setError(""); form.reset(); await load();
    } catch (reason) { setError(reason instanceof Error ? reason.message : "Incidentul nu a putut fi trimis."); }
  }

  const statusLabel = (status: string) => incidentStatuses.find(([key]) => key === status)?.[1] ?? status;
  return <section className="card mt-6 p-5">
    <h2 className="text-xl font-bold">Raportează o problemă</h2>
    {cabins.length === 0 && <p className="notice mt-3">Nu ai cabane cu permisiune de curățenie în perioada aceasta.</p>}
    {cabins.length > 0 && <form className="mt-3 grid gap-3" onSubmit={(event) => void submit(event)}>
      <label className="field"><span>Cabană</span><select name="cabinId" required defaultValue="">
        <option value="" disabled>Alege…</option>{cabins.map((cabin) => <option key={cabin.id} value={cabin.id}>{cabin.name}</option>)}
      </select></label>
      <label className="field"><span>Ce s-a întâmplat</span><input name="title" required maxLength={160} /></label>
      <label className="field"><span>Detalii</span><textarea name="description" maxLength={2000} /></label>
      <button className="button">Trimite proprietarului</button>
    </form>}
    {error && <p role="alert" className="error mt-3">{error}</p>}
    {incidents.map((incident) => <div key={incident.id} className="mt-3 rounded-lg bg-stone-50 p-3 text-sm">
      <strong>{incident.cabinName} · {incident.title}</strong>
      <p className="mt-1 flex flex-wrap items-center gap-2 text-stone-600"><StatusBadge kind="maintenance" status={incident.status} label={statusLabel(incident.status)} /><span>{new Date(incident.createdAt).toLocaleString("ro-RO")}</span></p>
    </div>)}
  </section>;
}
