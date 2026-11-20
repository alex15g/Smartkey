"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";
import { useT } from "../../lib/i18n/context";

type Request = <T,>(path: string, init?: RequestInit) => Promise<T>;
type CabinOption = { id: string; name: string };
export type Extra = {
  id: string; cabinId: string | null; name: string; description: string | null;
  price: number; mode: "PER_STAY" | "PER_NIGHT"; active: boolean;
};

function bodyOf(data: FormData) {
  return JSON.stringify({
    name: String(data.get("name") ?? ""), description: String(data.get("description") ?? "") || null,
    price: Number(data.get("price") ?? 0), mode: String(data.get("mode") ?? "PER_STAY"),
    cabinId: String(data.get("cabinId") ?? "") || null, active: data.get("active") === "on",
  });
}

function ItemFields({ item, cabins }: { item?: Extra; cabins: CabinOption[] }) {
  const t = useT();
  return <>
    <label className="field"><span>{t("owner.ex.name")}</span><input name="name" required maxLength={120} defaultValue={item?.name} /></label>
    <label className="field"><span>{t("owner.ex.price")}</span><input name="price" type="number" min={0} step="0.01" required defaultValue={item?.price ?? 0} /></label>
    <label className="field"><span>{t("owner.ex.mode")}</span><select name="mode" defaultValue={item?.mode ?? "PER_STAY"}>
      <option value="PER_STAY">{t("owner.ex.perStay")}</option><option value="PER_NIGHT">{t("owner.ex.perNight")}</option></select></label>
    <label className="field"><span>{t("owner.c.cabin")}</span><select name="cabinId" defaultValue={item?.cabinId ?? ""}>
      <option value="">{t("owner.ex.allCabins")}</option>
      {cabins.map((cabin) => <option key={cabin.id} value={cabin.id}>{cabin.name}</option>)}</select></label>
    <label className="field sm:col-span-2"><span>{t("owner.ex.descOptional")}</span><input name="description" maxLength={500} defaultValue={item?.description ?? ""} /></label>
    <label className="flex items-center gap-2 sm:col-span-2"><input type="checkbox" name="active" defaultChecked={item?.active ?? true} /> {t("owner.ex.activePublic")}</label>
  </>;
}

//the guest picks extras while booking, a booking keeps the price it was made with
export function ExtrasPanel({ cabins, request }: { cabins: CabinOption[]; request: Request }) {
  const t = useT();
  const [items, setItems] = useState<Extra[]>([]);
  const [error, setError] = useState("");
  const [editing, setEditing] = useState<string | null>(null);

  const load = useCallback(async () => {
    try { setItems(await request<Extra[]>("extras")); setError(""); }
    catch (reason) { setError(reason instanceof Error ? reason.message : t("owner.ex.loadFailed")); }
  }, [request, t]);
  useEffect(() => {
    const timer = window.setTimeout(() => { void load(); }, 0);
    return () => window.clearTimeout(timer);
  }, [load]);

  async function save(event: FormEvent<HTMLFormElement>, id: string | null) {
    event.preventDefault();
    const form = event.currentTarget;
    try {
      await request(id ? `extras/${id}` : "extras", { method: id ? "PUT" : "POST", body: bodyOf(new FormData(form)) });
      setEditing(null); form.reset(); await load();
    } catch (reason) { setError(reason instanceof Error ? reason.message : t("owner.ex.saveFailed")); }
  }

  const cabinName = (id: string | null) => id ? cabins.find((cabin) => cabin.id === id)?.name ?? t("owner.c.cabin") : t("owner.ex.allCabinsShort");

  return <section className="grid gap-5">
    <form className="card grid gap-3 p-5 sm:grid-cols-2" onSubmit={(event) => void save(event, null)}>
      <h2 className="text-lg font-bold sm:col-span-2">{t("owner.ex.add")}</h2>
      <p className="notice sm:col-span-2">{t("owner.ex.hint")}</p>
      <ItemFields cabins={cabins} />
      <button className="button sm:col-span-2">{t("owner.ex.save")}</button>
    </form>
    <article className="card p-5">
      <h2 className="text-xl font-bold">{t("owner.ex.title")}</h2>
      {error && <p role="alert" className="error mt-3">{error}</p>}
      {items.length === 0 && <p className="notice mt-3">{t("owner.ex.none")}</p>}
      {items.map((item) => <div key={item.id} className="mt-3 rounded-xl border border-stone-200 p-4">
        {editing === item.id
          ? <form className="grid gap-3 sm:grid-cols-2" onSubmit={(event) => void save(event, item.id)}>
            <ItemFields item={item} cabins={cabins} />
            <div className="flex gap-3 sm:col-span-2"><button className="button">{t("owner.c.save")}</button>
              <button type="button" className="button button-secondary" onClick={() => setEditing(null)}>{t("owner.rt.discard")}</button></div>
          </form>
          : <div><strong>{item.name}</strong> · {item.price} {item.mode === "PER_NIGHT" ? t("owner.ex.perNightShort") : t("owner.ex.perStayShort")} · {cabinName(item.cabinId)}{item.active ? "" : t("owner.ex.inactive")}
            {item.description && <p className="mt-1 text-sm text-stone-600">{item.description}</p>}
            <div className="mt-3 text-sm"><button className="text-emerald-800 underline" onClick={() => setEditing(item.id)}>{t("owner.c.edit")}</button></div></div>}
      </div>)}
    </article>
  </section>;
}
