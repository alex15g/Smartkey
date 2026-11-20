"use client";

import { useState } from "react";
import { useT } from "../../lib/i18n/context";
import { IcalEventsPanel, IcalImportEvent } from "./IcalEventsPanel";
import { Field, SelectField } from "./OwnerFormParts";
import type { Feed, OwnerContext } from "./owner-shared";

export function IcalSection({ ctx, setSelectedCabin }: { ctx: OwnerContext; setSelectedCabin: (cabinId: string) => void }) {
  const { request, cabins, property, selectedCabin, setNotice, run, selectedRangeQuery, refreshReservations } = ctx;
  const t = useT();
  const [feeds, setFeeds] = useState<Feed[]>([]);
  const [importedEvents, setImportedEvents] = useState<IcalImportEvent[]>([]);

  async function loadIcal() {
    const query = selectedRangeQuery({ ...(selectedCabin ? { cabinId: selectedCabin } : {}), includeRemoved: "true" });
    if (!query) return;
    const [feedRows, eventRows] = await Promise.all([
      request<Feed[]>(`ical/import-feeds${selectedCabin ? `?cabinId=${selectedCabin}` : ""}`),
      request<IcalImportEvent[]>(`ical/events?${query}`),
    ]); setFeeds(feedRows); setImportedEvents(eventRows);
  }

  return <section className="mt-6 grid gap-5"><div className="grid gap-5 lg:grid-cols-2"><form className="card grid gap-3 p-5" onSubmit={async (e) => { e.preventDefault(); const d = new FormData(e.currentTarget); await run(`ical/import-feeds/cabins/${String(d.get("cabinId"))}`, "POST", { url: String(d.get("url")) }); await loadIcal(); }}><h2 className="text-lg font-bold">{t("owner.ic.import")}</h2><p className="text-sm text-stone-500">{t("owner.ic.importHint")}</p><SelectField name="cabinId" label={t("owner.c.cabin")} options={cabins.map((c) => [c.id, c.name])} /><Field name="url" label={t("owner.ic.url")} type="url" placeholder="https://…" /><button className="button">{t("owner.ic.addFeed")}</button></form><article className="card p-5"><h2 className="text-lg font-bold">{t("owner.ic.export")}</h2><SelectField name="exportCabin" label={t("owner.c.cabin")} value={selectedCabin} options={cabins.map((c) => [c.id, c.name])} onChange={setSelectedCabin} /><p className="mt-3 text-sm text-stone-500">{t("owner.ic.exportHint")}</p><button className="button mt-3" onClick={async () => { const result = await run<{ url?: string }>(`ical/export-feeds/cabins/${selectedCabin}`, "POST"); if (result?.url) setNotice(t("owner.ic.copyNow", { url: result.url })); }}>{t("owner.ic.createRotate")}</button><button className="button button-secondary ml-2 mt-3" onClick={() => void run(`ical/export-feeds/cabins/${selectedCabin}`, "DELETE")}>{t("owner.ic.revoke")}</button></article></div><article className="card p-5"><div className="flex flex-wrap items-center justify-between gap-3"><h2 className="text-xl font-bold">{t("owner.ic.feeds")}</h2><button className="button button-secondary" onClick={() => void loadIcal()}>{t("owner.ic.reload")}</button></div><div className="mt-3 grid gap-2">{feeds.map((feed) => <div key={feed.id} className="flex flex-wrap items-center justify-between gap-3 rounded-xl bg-stone-50 p-3"><span>{t("owner.ic.feedLine", { cabin: cabins.find((c) => c.id === feed.cabinId)?.name ?? "", state: feed.enabled ? t("owner.ic.on") : t("owner.ic.off"), when: feed.lastSyncedAt ?? t("owner.ic.never") })}{feed.lastErrorCategory && t("owner.ic.feedError", { error: feed.lastErrorCategory })}</span><span className="flex gap-3"><button className="text-emerald-800 underline" onClick={async () => { await run(`ical/import-feeds/${feed.id}/sync`, "POST"); await loadIcal(); }}>{t("owner.ic.syncNow")}</button><button className="text-red-700 underline" onClick={() => void run(`ical/import-feeds/${feed.id}`, "DELETE").then(loadIcal)}>{t("owner.ic.remove")}</button></span></div>)}</div><IcalEventsPanel events={importedEvents} cabins={cabins} request={request}
          stayRules={{ timezone: property?.timezone ?? "Europe/Bucharest", checkInTime: property?.checkInTime ?? "15:00", checkOutTime: property?.checkOutTime ?? "11:00" }}
          onChanged={async () => { setNotice(t("owner.saved")); await loadIcal(); await refreshReservations(); }} /></article></section>;
}
