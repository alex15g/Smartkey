"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";
import { useT } from "../../lib/i18n/context";

type Request = <T,>(path: string, init?: RequestInit) => Promise<T>;
type Template = { items: string[]; required: boolean };

//one item per line; the template is copied into each new cleaning task
export function ChecklistTemplateEditor({ cabins, request }: { cabins: { id: string; name: string }[]; request: Request }) {
  const t = useT();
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
    } catch (reason) { setError(reason instanceof Error ? reason.message : t("owner.ck.loadFailed")); }
  }, [request, t]);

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
      setError(""); setMessage(t("owner.ct.saved"));
    } catch (reason) { setError(reason instanceof Error ? reason.message : t("owner.ct.saveFailed")); }
  }

  return <form className="card grid gap-3 p-5" onSubmit={(event) => void save(event)}>
    <h2 className="text-lg font-bold">{t("owner.ct.title")}</h2>
    <p className="text-sm text-stone-600">{t("owner.ct.hint")}</p>
    <label className="field"><span>{t("owner.c.cabin")}</span><select value={cabinId} onChange={(event) => setCabinId(event.target.value)}>
      <option value="">{t("owner.c.choose")}</option>{cabins.map((cabin) => <option key={cabin.id} value={cabin.id}>{cabin.name}</option>)}
    </select></label>
    {cabinId && <>
      <label className="field"><span>{t("owner.ct.items")}</span>
        <textarea rows={6} value={text} onChange={(event) => setText(event.target.value)} /></label>
      <label className="flex items-center gap-2 text-sm"><input type="checkbox" checked={required} onChange={(event) => setRequired(event.target.checked)} />
        {t("owner.ct.required")}</label>
      <button className="button">{t("owner.ct.save")}</button>
    </>}
    {error && <p role="alert" className="error">{error}</p>}
    {message && <p role="status" className="notice">{message}</p>}
  </form>;
}
