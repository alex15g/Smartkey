"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";

type Request = <T,>(path: string, init?: RequestInit) => Promise<T>;
type Template = { items: string[]; required: boolean };

//one item per line; the template is copied into each new cleaning task
export function ChecklistTemplateEditor({ cabins, request }: { cabins: { id: string; name: string }[]; request: Request }) {
  const [cabinId, setCabinId] = useState("");
  const [text, setText] = useState("");
  const [required, setRequired] = useState(false);
  const [message, setMessage] = useState("");
  const [error, setError] = useState("");

  const load = useCallback(async (id: string) => {
    if (!id) return;
    try {
      const template = await request<Template>(`cabins/${id}/checklist`);
      setText(template.items.join("\n")); setRequired(template.required); setError("");
    } catch (reason) { setError(reason instanceof Error ? reason.message : "Lista nu a putut fi încărcată."); }
  }, [request]);

  useEffect(() => {
    const timer = window.setTimeout(() => { void load(cabinId); }, 0);
    return () => window.clearTimeout(timer);
  }, [cabinId, load]);

  async function save(event: FormEvent) {
    event.preventDefault();
    setMessage("");
    try {
      const items = text.split("\n").map((line) => line.trim()).filter(Boolean);
      await request(`cabins/${cabinId}/checklist`, { method: "PUT", body: JSON.stringify({ items, required }) });
      setError(""); setMessage("Lista de verificare a fost salvată.");
    } catch (reason) { setError(reason instanceof Error ? reason.message : "Lista nu a putut fi salvată."); }
  }

  return <form className="card grid gap-3 p-5" onSubmit={(event) => void save(event)}>
    <h2 className="text-lg font-bold">Listă de verificare pentru curățenie</h2>
    <p className="text-sm text-stone-600">Lista se copiază în sarcinile noi. Sarcinile existente își păstrează lista.</p>
    <label className="field"><span>Cabană</span><select value={cabinId} onChange={(event) => setCabinId(event.target.value)}>
      <option value="">Alege…</option>{cabins.map((cabin) => <option key={cabin.id} value={cabin.id}>{cabin.name}</option>)}
    </select></label>
    {cabinId && <>
      <label className="field"><span>Puncte de verificat (unul pe linie)</span>
        <textarea rows={6} value={text} onChange={(event) => setText(event.target.value)} /></label>
      <label className="flex items-center gap-2 text-sm"><input type="checkbox" checked={required} onChange={(event) => setRequired(event.target.checked)} />
        Curățenia poate fi încheiată doar după bifarea tuturor punctelor</label>
      <button className="button">Salvează lista</button>
    </>}
    {error && <p role="alert" className="error">{error}</p>}
    {message && <p role="status" className="notice">{message}</p>}
  </form>;
}
