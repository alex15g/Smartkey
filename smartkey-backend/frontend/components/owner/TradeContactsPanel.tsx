"use client";

import { FormEvent, useState } from "react";

type Request = <T,>(path: string, init?: RequestInit) => Promise<T>;
export type TradeContact = {
  id: string; name: string; trade: string; phone: string | null; email: string | null; notes: string | null; active: boolean;
};

function bodyOf(data: FormData) {
  return JSON.stringify({
    name: String(data.get("name") ?? ""), trade: String(data.get("trade") ?? ""), phone: String(data.get("phone") ?? ""),
    email: String(data.get("email") ?? ""), notes: String(data.get("notes") ?? ""),
  });
}

export function TradeContactsPanel({ contacts, request, onChanged }: {
  contacts: TradeContact[]; request: Request; onChanged: () => Promise<void>;
}) {
  const [error, setError] = useState("");
  const [editing, setEditing] = useState<string | null>(null);

  async function save(event: FormEvent<HTMLFormElement>, id: string | null) {
    event.preventDefault();
    const form = event.currentTarget;
    try {
      await request(id ? `trade-contacts/${id}` : "trade-contacts", { method: id ? "PUT" : "POST", body: bodyOf(new FormData(form)) });
      setError(""); setEditing(null); form.reset(); await onChanged();
    } catch (reason) { setError(reason instanceof Error ? reason.message : "Contactul nu a putut fi salvat."); }
  }

  async function deactivate(contact: TradeContact) {
    try { await request(`trade-contacts/${contact.id}`, { method: "DELETE" }); setError(""); await onChanged(); }
    catch (reason) { setError(reason instanceof Error ? reason.message : "Contactul nu a putut fi dezactivat."); }
  }

  return <section className="mt-6 grid gap-5">
    <form className="card grid gap-3 p-5 sm:grid-cols-2" onSubmit={(event) => void save(event, null)}>
      <h2 className="text-lg font-bold sm:col-span-2">Adaugă meseriaș</h2>
      <label className="field"><span>Nume</span><input name="name" required maxLength={120} /></label>
      <label className="field"><span>Meserie</span><input name="trade" required maxLength={80} placeholder="Instalator, electrician" /></label>
      <label className="field"><span>Telefon</span><input name="phone" maxLength={40} /></label>
      <label className="field"><span>Email</span><input name="email" type="email" maxLength={254} /></label>
      <label className="field sm:col-span-2"><span>Note</span><textarea name="notes" maxLength={1000} /></label>
      <button className="button sm:col-span-2">Salvează meseriașul</button>
    </form>
    <article className="card p-5">
      <h2 className="text-xl font-bold">Meseriași</h2>
      {error && <p role="alert" className="error mt-3">{error}</p>}
      {contacts.length === 0 && <p className="notice mt-3">Nu există meseriași salvați.</p>}
      {contacts.map((contact) => <div key={contact.id} className="mt-3 rounded-xl border border-stone-200 p-4">
        {editing === contact.id
          ? <form className="grid gap-3 sm:grid-cols-2" onSubmit={(event) => void save(event, contact.id)}>
            <label className="field"><span>Nume</span><input name="name" required maxLength={120} defaultValue={contact.name} /></label>
            <label className="field"><span>Meserie</span><input name="trade" required maxLength={80} defaultValue={contact.trade} /></label>
            <label className="field"><span>Telefon</span><input name="phone" maxLength={40} defaultValue={contact.phone ?? ""} /></label>
            <label className="field"><span>Email</span><input name="email" type="email" maxLength={254} defaultValue={contact.email ?? ""} /></label>
            <label className="field sm:col-span-2"><span>Note</span><textarea name="notes" maxLength={1000} defaultValue={contact.notes ?? ""} /></label>
            <div className="flex gap-3 sm:col-span-2"><button className="button">Salvează</button>
              <button type="button" className="button button-secondary" onClick={() => setEditing(null)}>Renunță</button></div>
          </form>
          : <div className="flex flex-wrap items-start justify-between gap-3">
            <div>
              <strong>{contact.name} · {contact.trade}{!contact.active && " (inactiv)"}</strong>
              <p className="text-sm text-stone-600">{[contact.phone, contact.email].filter(Boolean).join(" · ")}</p>
              {contact.notes && <p className="text-sm text-stone-600">{contact.notes}</p>}
            </div>
            <div className="flex gap-3 text-sm">
              <button type="button" className="underline" onClick={() => setEditing(contact.id)}>Editează {contact.name}</button>
              {contact.active && <button type="button" className="text-red-700 underline" onClick={() => void deactivate(contact)}>Dezactivează {contact.name}</button>}
            </div>
          </div>}
      </div>)}
    </article>
  </section>;
}
