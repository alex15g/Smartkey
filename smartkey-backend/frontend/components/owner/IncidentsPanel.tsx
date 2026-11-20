"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";
import type { MessageKey } from "../../lib/i18n";
import { intlLocale } from "../../lib/i18n";
import { useLocale, useT } from "../../lib/i18n/context";
import { StatusBadge } from "../ui/StatusBadge";
import type { TradeContact } from "./TradeContactsPanel";

type Request = <T,>(path: string, init?: RequestInit) => Promise<T>;
export type Incident = {
  id: string; cabinId: string; cabinName: string; cleaningTaskId: string | null; reporterRole: "OWNER" | "STAFF";
  title: string; description: string | null; status: string; contactId: string | null; contactName: string | null; createdAt: string;
};

export const incidentStatuses: [string, MessageKey][] = [["OPEN", "owner.mt.open_"], ["IN_PROGRESS", "owner.mt.working"], ["RESOLVED", "owner.mt.resolved"]];

export function IncidentsPanel({ cabins, contacts, request }: {
  cabins: { id: string; name: string }[]; contacts: TradeContact[]; request: Request;
}) {
  const t = useT();
  const locale = useLocale();
  const [incidents, setIncidents] = useState<Incident[]>([]);
  const [error, setError] = useState("");

  const load = useCallback(async () => {
    try { setIncidents(await request<Incident[]>("incidents")); setError(""); }
    catch (reason) { setError(reason instanceof Error ? reason.message : t("owner.in.loadFailed")); }
  }, [request, t]);

  useEffect(() => {
    const timer = window.setTimeout(() => { void load(); }, 0);
    return () => window.clearTimeout(timer);
  }, [load]);

  async function create(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    const data = new FormData(form);
    try {
      await request("incidents", { method: "POST", body: JSON.stringify({
        cabinId: String(data.get("cabinId")), title: String(data.get("title")), description: String(data.get("description") ?? ""),
      }) });
      form.reset(); await load();
    } catch (reason) { setError(reason instanceof Error ? reason.message : t("owner.in.saveFailed")); }
  }

  async function update(event: FormEvent<HTMLFormElement>, incident: Incident) {
    event.preventDefault();
    const data = new FormData(event.currentTarget);
    try {
      await request(`incidents/${incident.id}`, { method: "PATCH", body: JSON.stringify({
        status: String(data.get("status")), contactId: data.get("contactId") ? String(data.get("contactId")) : null,
      }) });
      await load();
    } catch (reason) { setError(reason instanceof Error ? reason.message : t("owner.in.updateFailed")); }
  }

  const activeContacts = contacts.filter((contact) => contact.active);
  return <section className="mt-6 grid gap-5">
    <form className="card grid gap-3 p-5 sm:grid-cols-2" onSubmit={(event) => void create(event)}>
      <h2 className="text-lg font-bold sm:col-span-2">{t("owner.in.report")}</h2>
      <label className="field"><span>{t("owner.c.cabin")}</span><select name="cabinId" required defaultValue="">
        <option value="" disabled>{t("owner.c.choose")}</option>{cabins.map((cabin) => <option key={cabin.id} value={cabin.id}>{cabin.name}</option>)}
      </select></label>
      <label className="field"><span>{t("owner.c.title")}</span><input name="title" required maxLength={160} /></label>
      <label className="field sm:col-span-2"><span>{t("owner.c.description")}</span><textarea name="description" maxLength={2000} /></label>
      <button className="button sm:col-span-2">{t("owner.in.save")}</button>
    </form>
    <article className="card p-5">
      <h2 className="text-xl font-bold">{t("owner.in.title")}</h2>
      {error && <p role="alert" className="error mt-3">{error}</p>}
      {incidents.length === 0 && <p className="notice mt-3">{t("owner.in.none")}</p>}
      {incidents.map((incident) => <form key={incident.id} className="mt-3 grid gap-3 rounded-xl border border-stone-200 p-4 sm:grid-cols-[1fr_auto_auto_auto]"
        onSubmit={(event) => void update(event, incident)}>
        <div>
          <strong>{incident.cabinName} · {incident.title}</strong> <StatusBadge kind="maintenance" status={incident.status} />
          <p className="text-sm text-stone-600">{incident.reporterRole === "STAFF" ? t("owner.in.byStaff") : t("owner.in.byOwner")} · {new Date(incident.createdAt).toLocaleString(intlLocale(locale))}</p>
          {incident.description && <p className="text-sm text-stone-600">{incident.description}</p>}
        </div>
        <label className="field"><span>{t("owner.c.status")}</span><select name="status" defaultValue={incident.status}>
          {incidentStatuses.map(([key, label]) => <option key={key} value={key}>{t(label)}</option>)}
        </select></label>
        <label className="field"><span>{t("owner.mt.contact")}</span><select name="contactId" defaultValue={incident.contactId ?? ""}>
          <option value="">{t("owner.mt.noContact")}</option>
          {activeContacts.map((contact) => <option key={contact.id} value={contact.id}>{contact.name} ({contact.trade})</option>)}
          {incident.contactId && !activeContacts.some((contact) => contact.id === incident.contactId)
            && <option value={incident.contactId}>{incident.contactName ?? t("owner.in.inactiveContact")}</option>}
        </select></label>
        <button className="button self-end">{t("owner.c.save")}</button>
      </form>)}
    </article>
  </section>;
}
