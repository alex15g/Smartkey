"use client";

import { useCallback, useEffect, useState } from "react";
import { useT } from "../../lib/i18n/context";
import { SkeletonGroup } from "../ui/Skeleton";
import { StatusBadge } from "../ui/StatusBadge";
import { Field, Rows, SelectField, TextField } from "./OwnerFormParts";
import { TradeContact } from "./TradeContactsPanel";
import { today } from "./owner-shared";
import type { MaintenanceTicket, OwnerContext, Row } from "./owner-shared";

export function MaintenanceSection({ ctx, contacts }: { ctx: OwnerContext; contacts: TradeContact[] }) {
  const { accessToken, request, cabins, property, setError, run } = ctx;
  const t = useT();
  const [maintenanceTickets, setMaintenanceTickets] = useState<MaintenanceTicket[]>([]);
  const [loaded, setLoaded] = useState(false);
  const [events, setEvents] = useState<Row[]>([]);
  const loadMaintenance = useCallback(async () => {
    setMaintenanceTickets(await request<MaintenanceTicket[]>("maintenance/tickets"));
  }, [request]);
  useEffect(() => {
    if (!accessToken) return;
    const timer = window.setTimeout(() => { void loadMaintenance().catch((e) => setError(e.message)).finally(() => setLoaded(true)); }, 0);
    return () => window.clearTimeout(timer);
  }, [accessToken, loadMaintenance, setError]);

  return <section className="mt-6 grid gap-5"><form className="card grid gap-3 p-5 sm:grid-cols-2" onSubmit={async (event) => { event.preventDefault(); const data = new FormData(event.currentTarget); const result = await run("maintenance/tickets", "POST", { cabinId: String(data.get("cabinId")), title: String(data.get("title")), category: String(data.get("category")), description: String(data.get("description")), cost: data.get("cost") ? Number(data.get("cost")) : null, currency: String(data.get("currency")), openedAt: String(data.get("openedAt")), contactId: data.get("contactId") ? String(data.get("contactId")) : null }); if (result) await loadMaintenance(); }}><h2 className="text-lg font-bold sm:col-span-2">{t("owner.mt.open")}</h2><SelectField name="cabinId" label={t("owner.c.cabin")} options={cabins.map((cabin) => [cabin.id, cabin.name])} /><Field name="title" label={t("owner.c.title")} /><Field name="category" label={t("owner.c.category")} placeholder={t("owner.mt.categoryHint")} /><Field name="openedAt" label={t("owner.c.date")} type="date" defaultValue={today} /><Field name="cost" label={t("owner.c.cost")} type="number" min="0" step="0.01" /><Field name="currency" label={t("owner.c.currency")} defaultValue={property?.currency ?? "EUR"} /><label className="field"><span>{t("owner.mt.contactOptional")}</span><select name="contactId" defaultValue=""><option value="">{t("owner.mt.noContact")}</option>{contacts.filter((contact) => contact.active).map((contact) => <option key={contact.id} value={contact.id}>{contact.name} ({contact.trade})</option>)}</select></label><TextField name="description" label={t("owner.c.description")} /><button className="button sm:col-span-2">{t("owner.mt.saveTicket")}</button></form><article className="card p-5"><h2 className="text-xl font-bold">{t("owner.mt.tickets")}</h2>{!loaded && <SkeletonGroup rows={3} className="mt-3" />}{loaded && maintenanceTickets.length === 0 && <p className="notice mt-4">{t("owner.mt.none")}</p>}{maintenanceTickets.map((ticket) => <details key={ticket.id} className="mt-3 rounded-xl border border-stone-200 p-4"><summary className="cursor-pointer font-bold">{ticket.cabinName} · {ticket.title} <span className="ml-2 font-normal"><StatusBadge kind="maintenance" status={ticket.status} /></span></summary><p className="mt-2 text-sm text-stone-600">{ticket.category} · {ticket.cost ?? 0} {ticket.currency} · {ticket.description}</p><form className="mt-3 grid gap-3 sm:grid-cols-3" onSubmit={async (event) => { event.preventDefault(); const data = new FormData(event.currentTarget); const result = await run(`maintenance/tickets/${ticket.id}`, "PATCH", { status: String(data.get("status")), description: String(data.get("description")), cost: data.get("cost") ? Number(data.get("cost")) : null, contactId: data.get("contactId") ? String(data.get("contactId")) : null }); if (result) await loadMaintenance(); }}><SelectField name="status" label={t("owner.c.status")} value={ticket.status} options={[["OPEN", t("owner.mt.open_")], ["IN_PROGRESS", t("owner.mt.working")], ["RESOLVED", t("owner.mt.resolved")]]} /><Field name="cost" label={t("owner.c.cost")} type="number" min="0" step="0.01" defaultValue={String(ticket.cost ?? "")} /><Field name="description" label={t("owner.c.description")} defaultValue={ticket.description ?? ""} /><label className="field"><span>{t("owner.mt.contact")}</span><select name="contactId" defaultValue={ticket.contactId ?? ""}><option value="">{t("owner.mt.noContact")}</option>{contacts.filter((contact) => contact.active || contact.id === ticket.contactId).map((contact) => <option key={contact.id} value={contact.id}>{contact.name} ({contact.trade})</option>)}</select></label><button className="button sm:col-span-3">{t("owner.mt.saveChange")}</button></form><button className="mt-3 text-sm text-emerald-800 underline" onClick={async () => setEvents(await request<Row[]>(`maintenance/tickets/${ticket.id}/history`))}>{t("owner.mt.showHistory")}</button><Rows rows={events} empty={t("owner.mt.selectHistory")} fields={["action", "detail", "createdAt"]} /></details>)}</article></section>;
}
