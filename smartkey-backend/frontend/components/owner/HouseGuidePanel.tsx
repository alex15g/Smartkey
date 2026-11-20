"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";
import { useT } from "../../lib/i18n/context";

type Request = <T,>(path: string, init?: RequestInit) => Promise<T>;
export type GuideSection = { id: string; cabinId: string | null; cabinName: string | null; title: string; body: string; sortOrder: number };

function bodyOf(data: FormData) {
  return JSON.stringify({
    cabinId: String(data.get("cabinId") ?? "") || null, title: String(data.get("title") ?? ""),
    body: String(data.get("body") ?? ""), sortOrder: Number(data.get("sortOrder") ?? 0) || 0,
  });
}

function SectionFields({ cabins, section }: { cabins: { id: string; name: string }[]; section?: GuideSection }) {
  const t = useT();
  return <>
    <label className="field"><span>{t("owner.hg.appliesTo")}</span>
      <select name="cabinId" defaultValue={section?.cabinId ?? ""}>
        <option value="">{t("owner.hg.wholeProperty")}</option>
        {cabins.map((cabin) => <option key={cabin.id} value={cabin.id}>{cabin.name}</option>)}
      </select></label>
    <label className="field"><span>{t("owner.c.title")}</span><input name="title" required maxLength={120} defaultValue={section?.title} placeholder={t("owner.hg.titleHint")} /></label>
    <label className="field sm:col-span-2"><span>{t("owner.hg.text")}</span><textarea name="body" required maxLength={4000} defaultValue={section?.body} /></label>
    <label className="field"><span>{t("owner.c.order")}</span><input name="sortOrder" type="number" min={0} max={1000} defaultValue={section?.sortOrder ?? 0} /></label>
  </>;
}

//the guide is shown to the guest only after the owner confirms the stay
export function HouseGuidePanel({ cabins, request }: { cabins: { id: string; name: string }[]; request: Request }) {
  const t = useT();
  const [sections, setSections] = useState<GuideSection[]>([]);
  const [error, setError] = useState("");
  const [editing, setEditing] = useState<string | null>(null);

  const load = useCallback(async () => {
    try { setSections(await request<GuideSection[]>("house-guide")); setError(""); }
    catch (reason) { setError(reason instanceof Error ? reason.message : t("owner.hg.loadFailed")); }
  }, [request, t]);
  useEffect(() => {
    const timer = window.setTimeout(() => { void load(); }, 0);
    return () => window.clearTimeout(timer);
  }, [load]);

  async function save(event: FormEvent<HTMLFormElement>, id: string | null) {
    event.preventDefault();
    const form = event.currentTarget;
    try {
      await request(id ? `house-guide/${id}` : "house-guide", { method: id ? "PUT" : "POST", body: bodyOf(new FormData(form)) });
      setEditing(null); form.reset(); await load();
    } catch (reason) { setError(reason instanceof Error ? reason.message : t("owner.hg.saveFailed")); }
  }

  async function remove(section: GuideSection) {
    if (!window.confirm(t("owner.hg.confirmDelete", { title: section.title }))) return;
    try { await request(`house-guide/${section.id}`, { method: "DELETE" }); await load(); }
    catch (reason) { setError(reason instanceof Error ? reason.message : t("owner.hg.deleteFailed")); }
  }

  return <section className="mt-6 grid gap-5">
    <form className="card grid gap-3 p-5 sm:grid-cols-2" onSubmit={(event) => void save(event, null)}>
      <h2 className="text-lg font-bold sm:col-span-2">{t("owner.hg.add")}</h2>
      <p className="notice sm:col-span-2">{t("owner.hg.hint")}</p>
      <SectionFields cabins={cabins} />
      <button className="button sm:col-span-2">{t("owner.hg.save")}</button>
    </form>
    <article className="card p-5">
      <h2 className="text-xl font-bold">{t("owner.hg.title")}</h2>
      {error && <p role="alert" className="error mt-3">{error}</p>}
      {sections.length === 0 && <p className="notice mt-3">{t("owner.hg.none")}</p>}
      {sections.map((section) => <div key={section.id} className="mt-3 rounded-xl border border-stone-200 p-4">
        {editing === section.id
          ? <form className="grid gap-3 sm:grid-cols-2" onSubmit={(event) => void save(event, section.id)}>
            <SectionFields cabins={cabins} section={section} />
            <div className="flex gap-3 sm:col-span-2"><button className="button">{t("owner.c.save")}</button>
              <button type="button" className="button button-secondary" onClick={() => setEditing(null)}>{t("owner.rt.discard")}</button></div>
          </form>
          : <div><strong>{section.title}</strong><span className="ml-2 text-sm text-stone-500">{section.cabinName ?? t("owner.hg.wholeProperty")}</span>
            <p className="mt-2 whitespace-pre-wrap text-sm text-stone-600">{section.body}</p>
            <div className="mt-3 flex gap-4 text-sm"><button className="text-emerald-800 underline" onClick={() => setEditing(section.id)}>{t("owner.c.edit")}</button>
              <button className="text-red-700 underline" onClick={() => void remove(section)}>{t("owner.c.deleteAction")}</button></div></div>}
      </div>)}
    </article>
  </section>;
}
