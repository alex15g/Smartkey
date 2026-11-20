"use client";

import type { Dispatch, SetStateAction } from "react";
import { useT } from "../../lib/i18n/context";
import { Field, Rows } from "./OwnerFormParts";
import type { OwnerContext, Row } from "./owner-shared";

type Props = { ctx: OwnerContext; report: Row | null; setReport: Dispatch<SetStateAction<Row | null>> };

export function ReportsSection({ ctx, report, setReport }: Props) {
  const { request, from, to, setFrom, setTo, selectedRangeQuery, refreshOverview } = ctx;
  const t = useT();
  return <section className="mt-6 grid gap-5"><div className="card grid gap-3 p-5 sm:grid-cols-[1fr_1fr_auto_auto]"><Field name="reportFrom" label={t("owner.rpt.from")} type="date" value={from} onChange={setFrom} /><Field name="reportTo" label={t("owner.rpt.to")} type="date" value={to} onChange={setTo} /><button className="button self-end" onClick={async () => { await refreshOverview(); const query = selectedRangeQuery(); if (query) setReport(await request<Row>(`reports/summary?${query}`)); }}>{t("owner.rpt.update")}</button><button className="button button-secondary self-end" onClick={() => window.print()}>{t("owner.rpt.savePdf")}</button></div><article id="owner-report-document" className="card p-5"><h2 className="text-xl font-bold">{t("owner.rpt.title")}</h2><p className="mt-1 text-sm text-stone-500">{t("owner.rpt.hint")}</p><Rows rows={(report?.byCurrency as Row[]) ?? []} empty={t("owner.rpt.noMoney")} fields={["currency", "reservations", "booking_value", "collected"]} /><h3 className="mt-5 font-bold">{t("owner.rpt.byStatus")}</h3><Rows rows={(report?.statuses as Row[]) ?? []} empty={t("owner.rpt.noReservations")} fields={["status", "count"]} badges={{ status: "reservation" }} /><h3 className="mt-5 font-bold">{t("owner.rpt.byCabin")}</h3><Rows rows={(report?.byCabin as Row[]) ?? []} empty={t("owner.rpt.noCabins")} fields={["cabinName", "currency", "reservations", "bookingValue", "collected", "expenses", "netProfit", "occupiedNights", "occupancyPercent", "averageNightlyRate", "averageStayNights"]} /><h3 className="mt-5 font-bold">{t("owner.rpt.bySource")}</h3><Rows rows={(report?.bySource as Row[]) ?? []} empty={t("owner.rpt.noReservations")} fields={["source", "count"]} /><h3 className="mt-5 font-bold">{t("owner.rpt.monthly")}</h3><Rows rows={(report?.monthly as Row[]) ?? []} empty={t("owner.rpt.noReservations")} fields={["month", "currency", "reservations", "booking_value"]} /></article></section>;
}
