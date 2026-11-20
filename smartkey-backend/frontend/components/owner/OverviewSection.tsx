"use client";

import { Rows, formatValue } from "./OwnerFormParts";
import type { OwnerSectionId } from "./owner-sections";
import type { Cabin, Property, Row } from "./owner-shared";

type Props = { dashboard: Row | null; property: Property | null; cabins: Cabin[]; pricing: Record<string, string>; setSection: (section: OwnerSectionId) => void };

export function OverviewSection({ dashboard, property, cabins, pricing, setSection }: Props) {
  const counts = dashboard?.counts as Row | undefined;
  const overviewRows = dashboard?.upcoming as Row[] | undefined;
  return <section className="mt-6 grid gap-5">
      <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">{[["Cereri în așteptare", counts?.pending], ["Sosiri în perioada selectată", counts?.arrivals], ["Oaspeți cazați", counts?.checked_in], ["Cabane active", dashboard?.activeCabins], ["Plecari", counts?.departures], ["Plăți scadente în 7 zile", counts?.payments_due], ["Plăți restante", counts?.payments_overdue], ["Alerte (24 h)", counts?.alerts_24h]].map(([label, value]) => <article key={String(label)} className="card p-5"><p className="text-sm text-stone-500">{String(label)}</p><p className="mt-2 text-3xl font-bold text-emerald-950">{formatValue(value)}</p></article>)}</div>
      <div className="grid gap-5 lg:grid-cols-[1.2fr_.8fr]"><article className="card p-5"><div className="flex flex-wrap justify-between gap-3"><div><h2 className="text-xl font-bold">Următoarele sejururi</h2><p className="text-sm text-stone-500">Date reale din calendarul rezervărilor.</p></div><button className="button button-secondary" onClick={() => setSection("reservations")}>Deschide calendar</button></div><Rows rows={overviewRows ?? []} empty="Nu există rezervări în perioada următoare." fields={["guestName", "cabinName", "checkIn", "checkOut", "status"]} badges={{ status: "reservation" }} /></article>
        <article className="card p-5"><h2 className="text-xl font-bold">Configurare inițială</h2><Checklist items={[["Profilul proprietății", !!property?.name && !!property?.location], ["Cel puțin o cabană", cabins.length > 0], ["Tarif configurat", Object.keys(pricing).length > 0], ["Pagina publică activă", !!property?.publicVisible]]} onSelect={(key) => setSection(key)} /></article></div>
      <article className="card p-5"><h2 className="text-lg font-bold">Starea cabanelor</h2><Rows rows={(dashboard?.cabinStates as Row[]) ?? []} empty="Nu există cabane active." fields={["cabinName", "status"]} /></article>
      <article className="card p-5"><h2 className="text-lg font-bold">Plăți restante și scadente</h2>{((dashboard?.paymentsDue as Row[]) ?? []).length ? <ul className="mt-3 grid gap-2 text-sm">{((dashboard?.paymentsDue as Row[]) ?? []).map((item, index) => <li key={`${item.reservationId}-${item.kind}-${index}`} className="flex flex-wrap items-center gap-2"><strong>{String(item.guestName)}</strong><span className="text-stone-500">{String(item.cabinName)} · {item.kind === "DEPOSIT" ? "Avans" : "Sold"} · {new Date(String(item.dueAt)).toLocaleDateString("ro-RO")}</span>{item.overdue ? <span className="rounded-full bg-red-100 px-2 py-0.5 text-xs font-bold text-red-800">Plată restantă</span> : <span className="rounded-full bg-amber-100 px-2 py-0.5 text-xs font-bold text-amber-900">Scadentă în curând</span>}</li>)}</ul> : <p className="notice mt-3 text-sm">Nu există plăți restante sau scadente în următoarele 7 zile.</p>}</article>
      <article className="card p-5"><h2 className="text-lg font-bold">Alerte recente ale dispozitivelor</h2><p className="text-sm text-stone-500">Evenimente de securitate și funcționare din ultimele 24 de ore.</p><Rows rows={(dashboard?.alerts as Row[]) ?? []} empty="Nu există alerte recente." fields={["occurredAt", "cabinName", "type", "slotNumber"]} /></article>
    </section>;
}

function Checklist({ items, onSelect }: { items: [string, boolean][]; onSelect: (section: OwnerSectionId) => void }) {
  const keys: OwnerSectionId[] = ["property", "cabins", "pricing", "property"];
  return <ul className="mt-4 grid gap-3">{items.map(([label, done], index) => <li key={label} className="flex items-center justify-between gap-2 text-sm"><span><span aria-hidden="true" className={done ? "text-emerald-700" : "text-amber-700"}>{done ? "✓" : "○"}</span> {label}</span>{!done && <button className="text-emerald-800 underline" onClick={() => onSelect(keys[index])}>Configurează</button>}</li>)}</ul>;
}
