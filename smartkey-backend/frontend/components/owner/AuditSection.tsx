"use client";

import { useCallback, useEffect, useState } from "react";
import { calendarRangeInstants } from "../../lib/calendar-dates";
import { Rows } from "./OwnerFormParts";
import type { OwnerContext, Row } from "./owner-shared";

export function AuditSection({ ctx }: { ctx: OwnerContext }) {
  const { accessToken, request, property, from, to, setError } = ctx;
  const [auditRows, setAuditRows] = useState<Row[]>([]);
  const loadAudit = useCallback(async () => {
    const range = calendarRangeInstants(from, to, property?.timezone ?? "Europe/Bucharest");
    if (!range) return;
    const query = new URLSearchParams({ ...range, limit: "200" }).toString();
    setAuditRows(await request<Row[]>(`owner/audit?${query}`));
  }, [from, property?.timezone, request, to]);
  useEffect(() => {
    if (!accessToken) return;
    const timer = window.setTimeout(() => { void loadAudit().catch((e) => setError(e.message)); }, 0);
    return () => window.clearTimeout(timer);
  }, [accessToken, loadAudit, setError]);

  return <section className="mt-6 grid gap-5"><article className="card p-5"><div className="flex flex-wrap items-center justify-between gap-3"><div><h2 className="text-xl font-bold">Jurnal de audit</h2><p className="text-sm text-stone-600">Actiunile sensibile ale proprietarului, fara PIN-uri, parole sau corpuri de mesaje. Intervalul urmeaza filtrele calendarului.</p></div><button className="button button-secondary" onClick={() => void loadAudit()}>Reincarca</button></div><Rows rows={auditRows} empty="Nu exista actiuni in perioada selectata." fields={["createdAt", "action", "entityType", "entityId", "detail"]} /></article></section>;
}
