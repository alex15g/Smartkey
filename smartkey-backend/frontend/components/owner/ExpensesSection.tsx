"use client";

import { useCallback, useEffect, useState } from "react";
import { SkeletonGroup } from "../ui/Skeleton";
import { isValidCalendarRange } from "../../lib/calendar-dates";
import { Field, Rows, SelectField } from "./OwnerFormParts";
import { ReportPdfButton } from "./ReportPdfButton";
import { today } from "./owner-shared";
import type { Expense, OwnerContext, Row } from "./owner-shared";

export function ExpensesSection({ ctx }: { ctx: OwnerContext }) {
  const { accessToken, request, cabins, property, selectedCabin, from, to, setError, run, selectedRangeQuery, refreshOverview } = ctx;
  const [expenses, setExpenses] = useState<Expense[]>([]);
  const [loaded, setLoaded] = useState(false);
  const loadExpenses = useCallback(async () => {
    if (!isValidCalendarRange(from, to)) return;
    const query = `from=${encodeURIComponent(from)}&to=${encodeURIComponent(to)}${selectedCabin ? `&cabinId=${selectedCabin}` : ""}`;
    setExpenses(await request<Expense[]>(`expenses?${query}`));
  }, [from, request, selectedCabin, to]);
  useEffect(() => {
    if (!accessToken) return;
    const timer = window.setTimeout(() => { void loadExpenses().catch((e) => setError(e.message)).finally(() => setLoaded(true)); }, 0);
    return () => window.clearTimeout(timer);
  }, [accessToken, loadExpenses, setError]);

  async function downloadReport() {
    const query = selectedRangeQuery();
    if (!query) return;
    const response = await fetch(`/api/reports/summary.csv?${query}`, { headers: { Authorization: `Bearer ${accessToken}` } });
    if (!response.ok) { setError("Exportul raportului nu a reușit."); return; }
    const file = await response.blob(); const url = URL.createObjectURL(file); const link = document.createElement("a");
    link.href = url; link.download = "smartkey-report.csv"; link.click(); URL.revokeObjectURL(url);
  }

  return <section className="mt-6 grid gap-5"><div className="grid gap-5 lg:grid-cols-[340px_1fr]"><form className="card grid gap-3 p-5" onSubmit={async (event) => { event.preventDefault(); const form = event.currentTarget; const data = new FormData(form); const result = await run("expenses", "POST", { cabinId: String(data.get("cabinId")), category: String(data.get("category")), description: String(data.get("description")), amount: Number(data.get("amount")), currency: String(data.get("currency")), spentAt: String(data.get("spentAt")) }); if (result) { form.reset(); await loadExpenses(); await refreshOverview(); } }}><h2 className="text-lg font-bold">Înregistrează o cheltuială</h2><SelectField name="cabinId" label="Cabană" options={cabins.map((cabin) => [cabin.id, cabin.name])} /><Field name="category" label="Categorie" placeholder="Curățenie, reparații, utilități" /><Field name="description" label="Detalii" /><Field name="amount" label="Sumă" type="number" min="0.01" step="0.01" /><Field name="currency" label="Monedă" defaultValue={property?.currency ?? "EUR"} /><Field name="spentAt" label="Data cheltuielii" type="date" defaultValue={today} /><button className="button">Salvează cheltuială</button></form><article className="card p-5"><div className="flex flex-wrap justify-between gap-3"><div><h2 className="text-xl font-bold">Cheltuieli înregistrate</h2><p className="text-sm text-stone-500">Alege perioada și cabana din filtrele calendarului. Profitul net folosește încasările înregistrate minus cheltuieli în aceeași monedă.</p></div><div className="flex gap-2"><button className="button button-secondary h-fit" onClick={() => void downloadReport()}>Exportă CSV</button><ReportPdfButton query={selectedRangeQuery()} onError={setError} /></div></div>{loaded ? <Rows rows={expenses as unknown as Row[]} empty="Nu există cheltuieli în perioada aleasă." fields={["spentAt", "cabinName", "category", "description", "amount", "currency"]} /> : <SkeletonGroup rows={4} className="mt-4" />}{expenses.map((expense) => <button key={expense.id} className="mr-3 mt-3 text-sm text-red-700 underline" onClick={() => void run(`expenses/${expense.id}`, "DELETE").then(loadExpenses)}>Șterge {expense.category} - {expense.amount} {expense.currency}</button>)}</article></div></section>;
}
