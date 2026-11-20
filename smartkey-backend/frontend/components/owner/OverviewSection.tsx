"use client";

import { intlLocale, type MessageKey } from "../../lib/i18n";
import { useLocale, useT } from "../../lib/i18n/context";
import { Rows, formatValue } from "./OwnerFormParts";
import type { OwnerSectionId } from "./owner-sections";
import type { Cabin, Property, Row } from "./owner-shared";

const ALERT_STATS: MessageKey[] = ["owner.ov.paymentsOverdue", "owner.ov.alerts24"];

type Props = { dashboard: Row | null; property: Property | null; cabins: Cabin[]; pricing: Record<string, string>; setSection: (section: OwnerSectionId) => void };

export function OverviewSection({ dashboard, property, cabins, pricing, setSection }: Props) {
  const t = useT();
  const locale = useLocale();
  const counts = dashboard?.counts as Row | undefined;
  const overviewRows = dashboard?.upcoming as Row[] | undefined;
  const stats: [MessageKey, unknown][] = [
    ["owner.ov.pending", counts?.pending], ["owner.ov.arrivals", counts?.arrivals], ["owner.ov.checkedIn", counts?.checked_in],
    ["owner.ov.activeCabins", dashboard?.activeCabins], ["owner.ov.departures", counts?.departures],
    ["owner.ov.paymentsDue", counts?.payments_due], ["owner.ov.paymentsOverdue", counts?.payments_overdue], ["owner.ov.alerts24", counts?.alerts_24h],
  ];
  const paymentsDue = (dashboard?.paymentsDue as Row[]) ?? [];
  return <section className="mt-6 grid gap-5">
      <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">{stats.map(([label, value]) => {
        //an overdue payment or a recent alert is the only thing on this row that asks for action
        const needsAction = ALERT_STATS.includes(label) && Number(value) > 0;
        return <article key={label} className="card p-5"><p className="text-sm text-stone-600">{t(label)}</p><p className={`mt-2 text-3xl font-bold ${needsAction ? "text-red-800" : "text-emerald-950"}`}>{formatValue(value, locale)}</p></article>;
      })}</div>
      <div className="grid gap-5 lg:grid-cols-[1.2fr_.8fr]"><article className="card p-5"><div className="flex flex-wrap justify-between gap-3"><div><h2 className="text-xl font-bold">{t("owner.ov.upcoming")}</h2><p className="text-sm text-stone-500">{t("owner.ov.upcomingHint")}</p></div><button className="button button-secondary" onClick={() => setSection("reservations")}>{t("owner.ov.openCalendar")}</button></div><Rows rows={overviewRows ?? []} empty={t("owner.ov.noUpcoming")} fields={["guestName", "cabinName", "checkIn", "checkOut", "status"]} badges={{ status: "reservation" }} /></article>
        <article className="card p-5"><h2 className="text-xl font-bold">{t("owner.ov.setup")}</h2><Checklist items={[[t("owner.ov.setupProfile"), !!property?.name && !!property?.location], [t("owner.ov.setupCabin"), cabins.length > 0], [t("owner.ov.setupPricing"), Object.keys(pricing).length > 0], [t("owner.ov.setupPublic"), !!property?.publicVisible]]} onSelect={(key) => setSection(key)} /></article></div>
      <article className="card p-5"><h2 className="text-lg font-bold">{t("owner.ov.cabinStates")}</h2><Rows rows={(dashboard?.cabinStates as Row[]) ?? []} empty={t("owner.ov.noCabins")} fields={["cabinName", "status"]} badges={{ status: "cabin" }} /></article>
      <article className="card p-5"><h2 className="text-lg font-bold">{t("owner.ov.dueTitle")}</h2>{paymentsDue.length ? <ul className="mt-3 grid gap-2 text-sm">{paymentsDue.map((item, index) => <li key={`${item.reservationId}-${item.kind}-${index}`} className="flex flex-wrap items-center gap-2"><strong>{String(item.guestName)}</strong><span className="text-stone-500">{String(item.cabinName)} · {item.kind === "DEPOSIT" ? t("owner.ov.deposit") : t("owner.ov.balance")} · {new Date(String(item.dueAt)).toLocaleDateString(intlLocale(locale))}</span>{item.overdue ? <span className="badge badge-danger">{t("owner.ov.overdue")}</span> : <span className="badge badge-warn">{t("owner.ov.dueSoon")}</span>}</li>)}</ul> : <p className="notice mt-3 text-sm">{t("owner.ov.noDue")}</p>}</article>
      <article className="card p-5"><h2 className="text-lg font-bold">{t("owner.ov.alertsTitle")}</h2><p className="text-sm text-stone-500">{t("owner.ov.alertsHint")}</p><Rows rows={(dashboard?.alerts as Row[]) ?? []} empty={t("owner.ov.noAlerts")} fields={["occurredAt", "cabinName", "type", "slotNumber"]} /></article>
    </section>;
}

function Checklist({ items, onSelect }: { items: [string, boolean][]; onSelect: (section: OwnerSectionId) => void }) {
  const t = useT();
  const keys: OwnerSectionId[] = ["property", "cabins", "pricing", "property"];
  return <ul className="mt-4 grid gap-3">{items.map(([label, done], index) => <li key={label} className="flex items-center justify-between gap-2 text-sm"><span><span aria-hidden="true" className={done ? "text-emerald-700" : "text-amber-700"}>{done ? "✓" : "○"}</span> {label}</span>{!done && <button className="text-emerald-800 underline" onClick={() => onSelect(keys[index])}>{t("owner.ov.configure")}</button>}</li>)}</ul>;
}
