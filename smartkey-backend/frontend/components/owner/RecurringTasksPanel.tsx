"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";
import type { TradeContact } from "./TradeContactsPanel";

type Request = <T,>(path: string, init?: RequestInit) => Promise<T>;
export type RecurringTask = {
  id: string; cabinId: string; cabinName: string; title: string; category: string; description: string | null;
  contactId: string | null; contactName: string | null; currency: string; intervalDays: number; nextDueDate: string; active: boolean;
};

function bodyOf(data: FormData) {
  return JSON.stringify({
    cabinId: String(data.get("cabinId")), title: String(data.get("title")), category: String(data.get("category")),
    description: String(data.get("description") ?? ""), contactId: data.get("contactId") ? String(data.get("contactId")) : null,
    currency: String(data.get("currency")).toUpperCase(), intervalDays: Number(data.get("intervalDays")),
    nextDueDate: String(data.get("nextDueDate")),
  });
}

export function RecurringTasksPanel({ cabins, contacts, currency, request }: {
  cabins: { id: string; name: string }[]; contacts: TradeContact[]; currency: string; request: Request;
}) {
  const [tasks, setTasks] = useState<RecurringTask[]>([]);
  const [editing, setEditing] = useState<string | null>(null);
  const [error, setError] = useState("");

  const load = useCallback(async () => {
    try { setTasks(await request<RecurringTask[]>("recurring-tasks")); setError(""); }
    catch (reason) { setError(reason instanceof Error ? reason.message : "Sarcinile nu au putut fi încărcate."); }
  }, [request]);

  useEffect(() => {
    const timer = window.setTimeout(() => { void load(); }, 0);
    return () => window.clearTimeout(timer);
  }, [load]);

  async function save(event: FormEvent<HTMLFormElement>, id: string | null) {
    event.preventDefault();
    const form = event.currentTarget;
    try {
      await request(id ? `recurring-tasks/${id}` : "recurring-tasks", { method: id ? "PUT" : "POST", body: bodyOf(new FormData(form)) });
      setError(""); setEditing(null); form.reset(); await load();
    } catch (reason) { setError(reason instanceof Error ? reason.message : "Sarcina nu a putut fi salvată."); }
  }

  async function toggle(task: RecurringTask) {
    try {
      await request(`recurring-tasks/${task.id}/active`, { method: "PATCH", body: JSON.stringify({ active: !task.active }) });
      setError(""); await load();
    } catch (reason) { setError(reason instanceof Error ? reason.message : "Sarcina nu a putut fi actualizată."); }
  }

  const activeContacts = contacts.filter((contact) => contact.active);
  function fields(task?: RecurringTask) {
    return <>
      <label className="field"><span>Cabană</span><select name="cabinId" required defaultValue={task?.cabinId ?? ""}>
        <option value="" disabled>Alege…</option>{cabins.map((cabin) => <option key={cabin.id} value={cabin.id}>{cabin.name}</option>)}
      </select></label>
      <label className="field"><span>Titlu</span><input name="title" required maxLength={160} defaultValue={task?.title} /></label>
      <label className="field"><span>Categorie</span><input name="category" required maxLength={80} placeholder="Inspecție, curățenie, mentenanță" defaultValue={task?.category} /></label>
      <label className="field"><span>Meseriaș (opțional)</span><select name="contactId" defaultValue={task?.contactId ?? ""}>
        <option value="">Fără meseriaș</option>
        {activeContacts.map((contact) => <option key={contact.id} value={contact.id}>{contact.name} ({contact.trade})</option>)}
        {task?.contactId && !activeContacts.some((contact) => contact.id === task.contactId)
          && <option value={task.contactId}>{task.contactName ?? "Meseriaș inactiv"}</option>}
      </select></label>
      <label className="field"><span>Interval (zile)</span><input name="intervalDays" type="number" min={1} max={366} required defaultValue={task?.intervalDays ?? 30} /></label>
      <label className="field"><span>Următoarea scadență</span><input name="nextDueDate" type="date" required defaultValue={task?.nextDueDate} /></label>
      <label className="field"><span>Monedă</span><input name="currency" required maxLength={3} defaultValue={task?.currency ?? currency} /></label>
      <label className="field sm:col-span-2"><span>Descriere</span><textarea name="description" maxLength={2000} defaultValue={task?.description ?? ""} /></label>
    </>;
  }

  return <section className="mt-6 grid gap-5">
    <form className="card grid gap-3 p-5 sm:grid-cols-2" onSubmit={(event) => void save(event, null)}>
      <h2 className="text-lg font-bold sm:col-span-2">Adaugă sarcină recurentă</h2>
      <p className="notice sm:col-span-2">La scadență se deschide automat un tichet de mentenanță pentru cabană, iar următoarea scadență avansează cu intervalul ales.</p>
      {fields()}
      <button className="button sm:col-span-2">Salvează sarcina</button>
    </form>
    <article className="card p-5">
      <h2 className="text-xl font-bold">Sarcini recurente</h2>
      {error && <p role="alert" className="error mt-3">{error}</p>}
      {tasks.length === 0 && <p className="notice mt-3">Nu există sarcini recurente.</p>}
      {tasks.map((task) => <div key={task.id} className="mt-3 rounded-xl border border-stone-200 p-4">
        {editing === task.id
          ? <form className="grid gap-3 sm:grid-cols-2" onSubmit={(event) => void save(event, task.id)}>
            {fields(task)}
            <div className="flex gap-3 sm:col-span-2"><button className="button">Salvează</button>
              <button type="button" className="button button-secondary" onClick={() => setEditing(null)}>Renunță</button></div>
          </form>
          : <div className="flex flex-wrap items-start justify-between gap-3">
            <div>
              <strong>{task.cabinName} · {task.title}{!task.active && " (inactivă)"}</strong>
              <p className="text-sm text-stone-600">{task.category} · la fiecare {task.intervalDays} zile · următoarea scadență {task.nextDueDate}</p>
              {task.contactName && <p className="text-sm text-stone-600">Meseriaș: {task.contactName}</p>}
            </div>
            <div className="flex gap-3 text-sm">
              <button type="button" className="underline" onClick={() => setEditing(task.id)}>Editează {task.title}</button>
              <button type="button" className="underline" onClick={() => void toggle(task)}>{task.active ? "Dezactivează" : "Activează"} {task.title}</button>
            </div>
          </div>}
      </div>)}
    </article>
  </section>;
}
