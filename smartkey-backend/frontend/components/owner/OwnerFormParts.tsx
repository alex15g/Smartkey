import { DEFAULT_LOCALE, hasMessage, translate, type Locale } from "../../lib/i18n";
import { formatDateTime } from "../../lib/booking";
import { useLocale, useT } from "../../lib/i18n/context";
import { StatusBadge } from "../ui/StatusBadge";
import type { StatusKind } from "../../lib/status";
import type { Row } from "./owner-shared";

export function Field({ name, label, type = "text", min, max, step, defaultValue, value, onChange, placeholder }: { name: string; label: string; type?: string; min?: string; max?: string; step?: string; defaultValue?: string; value?: string; onChange?: (value: string) => void; placeholder?: string }) {
  return <div className="field"><label htmlFor={name}>{label}</label><input id={name} name={name} type={type} min={min} max={max} step={step} defaultValue={defaultValue} value={value} onChange={onChange ? (e) => onChange(e.target.value) : undefined} placeholder={placeholder} required={type !== "time" && type !== "number"} /></div>;
}

export function TextField({ name, label, defaultValue = "" }: { name: string; label: string; defaultValue?: string }) {
  return <div className="field sm:col-span-2"><label htmlFor={name}>{label}</label><textarea id={name} name={name} rows={3} defaultValue={defaultValue} /></div>;
}

//optional marks a select that may stay empty, like a filter: it carries its own "all" entry instead of a placeholder
export function SelectField({ name, label, options, value, onChange, optional = false }: { name: string; label: string; options: [string, string][]; value?: string; onChange?: (value: string) => void; optional?: boolean }) {
  const t = useT();
  return <div className="field"><label htmlFor={name}>{label}</label>
    <select id={name} name={name} value={value} onChange={onChange ? (e) => onChange(e.target.value) : undefined} required={!optional}>
      {!optional && <option value="" disabled>{t("owner.choose")}</option>}
      {options.map(([key, title]) => <option key={key} value={key}>{title}</option>)}
    </select></div>;
}

//badges turns the listed columns into status badges, the value is the kind of status
//stack turns the table into labelled rows below 640px instead of scrolling it sideways
export function Rows({ rows, empty, fields, badges = {}, stack = false }: { rows: Row[]; empty: string; fields: string[]; badges?: Record<string, StatusKind>; stack?: boolean }) {
  const locale = useLocale();
  if (!rows.length) return <p className="notice notice-empty mt-3 text-sm">{empty}</p>;
  return <div className={`mt-4 overflow-x-auto rounded-lg border border-stone-200${stack ? " owner-rows-stack" : ""}`}>
    <table className={`w-full text-left text-sm${stack ? "" : " min-w-[600px]"}`}>
      <thead><tr>{fields.map((field) => <th key={field} scope="col" className="border-b border-stone-200 px-3 py-2 font-semibold whitespace-nowrap">{columnLabel(field, locale)}</th>)}</tr></thead>
      <tbody>{rows.map((row, index) => <tr key={String(row.id ?? index)}>{fields.map((field) => <td key={field} data-label={columnLabel(field, locale)} className="border-b border-stone-100 px-3 py-2">{badges[field] && row[field] ? <StatusBadge kind={badges[field]} status={String(row[field])} /> : formatValue(row[field], locale)}</td>)}</tr>)}</tbody>
    </table>
  </div>;
}

//column titles come from the portal dictionary, unknown fields keep their api name
function columnLabel(field: string, locale: Locale) {
  const key = `owner.col.${field}`;
  return hasMessage(key) ? translate(locale, key) : field;
}

export function formatValue(value: unknown, locale: Locale = DEFAULT_LOCALE) {
  if (value == null || value === "") return "—";
  if (typeof value === "boolean") return translate(locale, value ? "owner.yes" : "owner.no");
  const stringValue = String(value);
  if (/\d{4}-\d\d-\d\dT/.test(stringValue)) return formatDateTime(stringValue, locale);
  return stringValue;
}
