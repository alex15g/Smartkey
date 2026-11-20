"use client";

import { useCallback, useEffect, useState } from "react";
import { SkeletonGroup } from "../ui/Skeleton";
import { calendarRangeInstants } from "../../lib/calendar-dates";
import { Rows } from "./OwnerFormParts";
import type { OwnerContext, Row } from "./owner-shared";

export function AuditSection({ ctx }: { ctx: OwnerContext }) {
  const { accessToken, request, property, from, to, setError } = ctx;
  const [auditRows, setAuditRows] = useState<Row[]>([]);
  const [loaded, setLoaded] = useState(false);
  const loadAudit = useCallback(async () => {
    const range = calendarRangeInstants(from, to, property?.timezone ?? "Europe/Bucharest");
    if (!range) return;
    const query = new URLSearchParams({ ...range, limit: "200" }).toString();
    setAuditRows(await request<Row[]>(`owner/audit?${query}`));
  }, [from, property?.timezone, request, to]);
  useEffect(() => {
    if (!accessToken) return;
    const timer = window.setTimeout(() => { void loadAudit().catch((e) => setError(e.message)).finally(() => setLoaded(true)); }, 0);
    return () => window.clearTimeout(timer);
  }, [accessToken, loadAudit, setError]);

  return <section className="mt-6 grid gap-5"><article className="card p-5"><div className="flex flex-wrap items-center justify-between gap-3"><div><h2 className="text-xl font-bold">Jurnal de audit</h2><p className="text-sm text-stone-600">Acțiunile sensibile ale proprietarului, fără PIN-uri, parole sau corpuri de mesaje. Intervalul urmează filtrele calendarului.</p></div><button className="button button-secondary" onClick={() => void loadAudit()}>Reîncarcă</button></div>{loaded ? <Rows rows={auditRows} empty="Nu există acțiuni în perioada selectată." fields={["createdAt", "action", "entityType", "entityId", "detail"]} /> : <SkeletonGroup rows={4} className="mt-4" />}</article></section>;
}
