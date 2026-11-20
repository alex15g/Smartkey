import { StatusBadge } from "../ui/StatusBadge";
import type { StatusKind } from "../../lib/status";
import type { Row } from "./owner-shared";

//column titles for the generic table, unknown fields keep their api name
const columnLabels: Record<string, string> = {
  action: "Acțiune", amount: "Sumă", attempts: "Încercări", averageNightlyRate: "Tarif mediu / noapte", averageStayNights: "Durată medie (nopți)",
  bookingValue: "Valoare rezervări", cabinName: "Cabană", category: "Categorie", checkIn: "Check-in", checkOut: "Check-out", collected: "Încasat",
  count: "Număr", createdAt: "Creat la", currency: "Monedă", description: "Descriere", detail: "Detalii", email: "Email", endAt: "Sfârșit",
  endDate: "Sfârșit", entityId: "ID entitate", entityType: "Entitate", eventType: "Eveniment", expenses: "Cheltuieli", expiresAt: "Expiră la",
  guestName: "Oaspete", lastError: "Ultima eroare", minNights: "Nopți minime", month: "Lună", name: "Nume", netProfit: "Profit net",
  nightPrice: "Preț / noapte", occupancyPercent: "Ocupare (%)", occupiedNights: "Nopți ocupate", occurredAt: "Moment", paymentStatus: "Plată",
  permission: "Permisiune", reason: "Motiv", reservations: "Rezervări", scheduledAt: "Programat", sentAt: "Trimis", slotNumber: "Slot",
  source: "Sursă", spentAt: "Data", startAt: "Început", startDate: "Început", status: "Stare", summary: "Rezumat", totalPrice: "Total",
  type: "Tip", weekendNightPrice: "Preț / noapte de weekend",
};

export function Field({ name, label, type = "text", min, max, step, defaultValue, value, onChange, placeholder }: { name: string; label: string; type?: string; min?: string; max?: string; step?: string; defaultValue?: string; value?: string; onChange?: (value: string) => void; placeholder?: string }) {
  return <div className="field"><label htmlFor={name}>{label}</label><input id={name} name={name} type={type} min={min} max={max} step={step} defaultValue={defaultValue} value={value} onChange={onChange ? (e) => onChange(e.target.value) : undefined} placeholder={placeholder} required={type !== "time" && type !== "number"} /></div>;
}

export function TextField({ name, label, defaultValue = "" }: { name: string; label: string; defaultValue?: string }) {
  return <div className="field sm:col-span-2"><label htmlFor={name}>{label}</label><textarea id={name} name={name} rows={3} defaultValue={defaultValue} /></div>;
}

export function SelectField({ name, label, options, value, onChange }: { name: string; label: string; options: [string, string][]; value?: string; onChange?: (value: string) => void }) {
  return <div className="field"><label htmlFor={name}>{label}</label><select id={name} name={name} value={value} onChange={onChange ? (e) => onChange(e.target.value) : undefined} required><option value="" disabled>Alege…</option>{options.map(([key, title]) => <option key={key} value={key}>{title}</option>)}</select></div>;
}

//badges turns the listed columns into status badges, the value is the kind of status
export function Rows({ rows, empty, fields, badges = {} }: { rows: Row[]; empty: string; fields: string[]; badges?: Record<string, StatusKind> }) {
  if (!rows.length) return <p className="notice mt-3 text-sm">{empty}</p>;
  return <div className="mt-4 overflow-x-auto rounded-lg border border-stone-200"><table className="w-full min-w-[600px] text-left text-sm"><thead><tr>{fields.map((field) => <th key={field} className="border-b border-stone-200 px-3 py-2 font-semibold whitespace-nowrap">{columnLabels[field] ?? field}</th>)}</tr></thead><tbody>{rows.map((row, index) => <tr key={String(row.id ?? index)}>{fields.map((field) => <td key={field} className="border-b border-stone-100 px-3 py-2">{badges[field] && row[field] ? <StatusBadge kind={badges[field]} status={String(row[field])} /> : formatValue(row[field])}</td>)}</tr>)}</tbody></table></div>;
}

export function formatValue(value: unknown) {
  if (value == null || value === "") return "—";
  if (typeof value === "boolean") return value ? "Da" : "Nu";
  const stringValue = String(value);
  if (/\d{4}-\d\d-\d\dT/.test(stringValue)) return new Date(stringValue).toLocaleString("ro-RO");
  return stringValue;
}
