"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";

type Request = <T,>(path: string, init?: RequestInit) => Promise<T>;
export type FaqItem = { id: string; question: string; answer: string; sortOrder: number };

function bodyOf(data: FormData) {
  return JSON.stringify({
    question: String(data.get("question") ?? ""), answer: String(data.get("answer") ?? ""),
    sortOrder: Number(data.get("sortOrder") ?? 0) || 0,
  });
}

function ItemFields({ item }: { item?: FaqItem }) {
  return <>
    <label className="field sm:col-span-2"><span>Întrebare</span><input name="question" required maxLength={200} defaultValue={item?.question} /></label>
    <label className="field sm:col-span-2"><span>Răspuns</span><textarea name="answer" required maxLength={2000} defaultValue={item?.answer} /></label>
    <label className="field"><span>Ordine</span><input name="sortOrder" type="number" min={0} max={1000} defaultValue={item?.sortOrder ?? 0} /></label>
  </>;
}

//the items are public on the contact page of the property
export function FaqPanel({ request }: { request: Request }) {
  const [items, setItems] = useState<FaqItem[]>([]);
  const [error, setError] = useState("");
  const [editing, setEditing] = useState<string | null>(null);

  const load = useCallback(async () => {
    try { setItems(await request<FaqItem[]>("faq")); setError(""); }
    catch (reason) { setError(reason instanceof Error ? reason.message : "Întrebările nu au putut fi încărcate."); }
  }, [request]);
  useEffect(() => {
    const timer = window.setTimeout(() => { void load(); }, 0);
    return () => window.clearTimeout(timer);
  }, [load]);

  async function save(event: FormEvent<HTMLFormElement>, id: string | null) {
    event.preventDefault();
    const form = event.currentTarget;
    try {
      await request(id ? `faq/${id}` : "faq", { method: id ? "PUT" : "POST", body: bodyOf(new FormData(form)) });
      setEditing(null); form.reset(); await load();
    } catch (reason) { setError(reason instanceof Error ? reason.message : "Întrebarea nu a putut fi salvată."); }
  }

  async function remove(item: FaqItem) {
    if (!window.confirm("Ștergi această întrebare?")) return;
    try { await request(`faq/${item.id}`, { method: "DELETE" }); await load(); }
    catch (reason) { setError(reason instanceof Error ? reason.message : "Întrebarea nu a putut fi ștearsă."); }
  }

  return <section className="mt-6 grid gap-5">
    <form className="card grid gap-3 p-5 sm:grid-cols-2" onSubmit={(event) => void save(event, null)}>
      <h2 className="text-lg font-bold sm:col-span-2">Adaugă întrebare frecventă</h2>
      <p className="notice sm:col-span-2">Apare public pe pagina de contact a proprietății. Datele de contact (email, telefon) se editează în secțiunea Proprietate.</p>
      <ItemFields />
      <button className="button sm:col-span-2">Salvează întrebarea</button>
    </form>
    <article className="card p-5">
      <h2 className="text-xl font-bold">Întrebări frecvente</h2>
      {error && <p role="alert" className="error mt-3">{error}</p>}
      {items.length === 0 && <p className="notice mt-3">Nu există întrebări publicate.</p>}
      {items.map((item) => <div key={item.id} className="mt-3 rounded-xl border border-stone-200 p-4">
        {editing === item.id
          ? <form className="grid gap-3 sm:grid-cols-2" onSubmit={(event) => void save(event, item.id)}>
            <ItemFields item={item} />
            <div className="flex gap-3 sm:col-span-2"><button className="button">Salvează</button>
              <button type="button" className="button button-secondary" onClick={() => setEditing(null)}>Renunță</button></div>
          </form>
          : <div><strong>{item.question}</strong>
            <p className="mt-2 whitespace-pre-wrap text-sm text-stone-600">{item.answer}</p>
            <div className="mt-3 flex gap-4 text-sm"><button className="text-emerald-800 underline" onClick={() => setEditing(item.id)}>Editează</button>
              <button className="text-red-700 underline" onClick={() => void remove(item)}>Șterge</button></div></div>}
      </div>)}
    </article>
  </section>;
}
