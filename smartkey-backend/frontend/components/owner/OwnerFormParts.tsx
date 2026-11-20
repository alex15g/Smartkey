import type { Row } from "./owner-shared";

export function Field({ name, label, type = "text", min, max, step, defaultValue, value, onChange, placeholder }: { name: string; label: string; type?: string; min?: string; max?: string; step?: string; defaultValue?: string; value?: string; onChange?: (value: string) => void; placeholder?: string }) {
  return <div className="field"><label htmlFor={name}>{label}</label><input id={name} name={name} type={type} min={min} max={max} step={step} defaultValue={defaultValue} value={value} onChange={onChange ? (e) => onChange(e.target.value) : undefined} placeholder={placeholder} required={type !== "time" && type !== "number"} /></div>;
}

export function TextField({ name, label, defaultValue = "" }: { name: string; label: string; defaultValue?: string }) {
  return <div className="field sm:col-span-2"><label htmlFor={name}>{label}</label><textarea id={name} name={name} rows={3} defaultValue={defaultValue} /></div>;
}

export function SelectField({ name, label, options, value, onChange }: { name: string; label: string; options: [string, string][]; value?: string; onChange?: (value: string) => void }) {
  return <div className="field"><label htmlFor={name}>{label}</label><select id={name} name={name} value={value} onChange={onChange ? (e) => onChange(e.target.value) : undefined} required><option value="" disabled>Alege…</option>{options.map(([key, title]) => <option key={key} value={key}>{title}</option>)}</select></div>;
}

export function Rows({ rows, empty, fields }: { rows: Row[]; empty: string; fields: string[] }) {
  if (!rows.length) return <p className="notice mt-3 text-sm">{empty}</p>;
  return <div className="mt-4 overflow-x-auto"><table className="w-full min-w-[600px] text-left text-sm"><thead><tr>{fields.map((field) => <th key={field} className="border-b border-stone-200 px-3 py-2 font-semibold">{field}</th>)}</tr></thead><tbody>{rows.map((row, index) => <tr key={String(row.id ?? index)}>{fields.map((field) => <td key={field} className="border-b border-stone-100 px-3 py-2">{formatValue(row[field])}</td>)}</tr>)}</tbody></table></div>;
}

export function formatValue(value: unknown) {
  if (value == null || value === "") return "—";
  if (typeof value === "boolean") return value ? "Da" : "Nu";
  const stringValue = String(value);
  if (/\d{4}-\d\d-\d\dT/.test(stringValue)) return new Date(stringValue).toLocaleString("ro-RO");
  return stringValue;
}
