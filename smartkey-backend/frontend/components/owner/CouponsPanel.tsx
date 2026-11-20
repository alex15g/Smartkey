"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";

type Request = <T,>(path: string, init?: RequestInit) => Promise<T>;
type CabinOption = { id: string; name: string };
export type Coupon = {
  id: string; cabinId: string | null; code: string; type: "PERCENT" | "FIXED"; value: number;
  validFrom: string | null; validTo: string | null; maxUses: number | null; usedCount: number; active: boolean;
};

function bodyOf(data: FormData) {
  const maxUses = String(data.get("maxUses") ?? "");
  return JSON.stringify({
    code: String(data.get("code") ?? "").trim(), type: String(data.get("type") ?? "PERCENT"),
    value: Number(data.get("value") ?? 0), validFrom: String(data.get("validFrom") ?? "") || null,
    validTo: String(data.get("validTo") ?? "") || null, maxUses: maxUses ? Number(maxUses) : null,
    cabinId: String(data.get("cabinId") ?? "") || null, active: data.get("active") === "on",
  });
}

function ItemFields({ item, cabins }: { item?: Coupon; cabins: CabinOption[] }) {
  return <>
    <label className="field"><span>Cod</span><input name="code" required minLength={3} maxLength={40} pattern="[A-Za-z0-9_\-]{3,40}" defaultValue={item?.code} /></label>
    <label className="field"><span>Tip</span><select name="type" defaultValue={item?.type ?? "PERCENT"}>
      <option value="PERCENT">Procent din cazare</option><option value="FIXED">Sumă fixă</option></select></label>
    <label className="field"><span>Valoare</span><input name="value" type="number" min={0.01} step="0.01" required defaultValue={item?.value ?? ""} /></label>
    <label className="field"><span>Utilizări maxime (gol = nelimitat)</span><input name="maxUses" type="number" min={1} defaultValue={item?.maxUses ?? ""} /></label>
    <label className="field"><span>Valabil de la</span><input name="validFrom" type="date" defaultValue={item?.validFrom ?? ""} /></label>
    <label className="field"><span>Valabil până la</span><input name="validTo" type="date" defaultValue={item?.validTo ?? ""} /></label>
    <label className="field sm:col-span-2"><span>Cabană</span><select name="cabinId" defaultValue={item?.cabinId ?? ""}>
      <option value="">Toate cabanele proprietății</option>
      {cabins.map((cabin) => <option key={cabin.id} value={cabin.id}>{cabin.name}</option>)}</select></label>
    <label className="flex items-center gap-2 sm:col-span-2"><input type="checkbox" name="active" defaultChecked={item?.active ?? true} /> Activ</label>
  </>;
}

//a coupon only reduces the accommodation, and a use is not given back when a booking is cancelled
export function CouponsPanel({ cabins, request }: { cabins: CabinOption[]; request: Request }) {
  const [items, setItems] = useState<Coupon[]>([]);
  const [error, setError] = useState("");
  const [editing, setEditing] = useState<string | null>(null);

  const load = useCallback(async () => {
    try { setItems(await request<Coupon[]>("coupons")); setError(""); }
    catch (reason) { setError(reason instanceof Error ? reason.message : "Cupoanele nu au putut fi încărcate."); }
  }, [request]);
  useEffect(() => {
    const timer = window.setTimeout(() => { void load(); }, 0);
    return () => window.clearTimeout(timer);
  }, [load]);

  async function save(event: FormEvent<HTMLFormElement>, id: string | null) {
    event.preventDefault();
    const form = event.currentTarget;
    try {
      await request(id ? `coupons/${id}` : "coupons", { method: id ? "PUT" : "POST", body: bodyOf(new FormData(form)) });
      setEditing(null); form.reset(); await load();
    } catch (reason) { setError(reason instanceof Error ? reason.message : "Cuponul nu a putut fi salvat."); }
  }

  const cabinName = (id: string | null) => id ? cabins.find((cabin) => cabin.id === id)?.name ?? "Cabană" : "Toate cabanele";
  const window_ = (item: Coupon) => item.validFrom || item.validTo ? `${item.validFrom ?? "…"} – ${item.validTo ?? "…"}` : "fără limită de dată";

  return <section className="grid gap-5">
    <form className="card grid gap-3 p-5 sm:grid-cols-2" onSubmit={(event) => void save(event, null)}>
      <h2 className="text-lg font-bold sm:col-span-2">Adaugă un cupon de reducere</h2>
      <p className="notice sm:col-span-2">Oaspetele introduce codul în formularul de rezervare. Codul este unic în proprietate, iar litere mari sau mici nu contează.</p>
      <ItemFields cabins={cabins} />
      <button className="button sm:col-span-2">Salvează cuponul</button>
    </form>
    <article className="card p-5">
      <h2 className="text-xl font-bold">Cupoane</h2>
      {error && <p role="alert" className="error mt-3">{error}</p>}
      {items.length === 0 && <p className="notice mt-3">Nu există cupoane.</p>}
      {items.map((item) => <div key={item.id} className="mt-3 rounded-xl border border-stone-200 p-4">
        {editing === item.id
          ? <form className="grid gap-3 sm:grid-cols-2" onSubmit={(event) => void save(event, item.id)}>
            <ItemFields item={item} cabins={cabins} />
            <div className="flex gap-3 sm:col-span-2"><button className="button">Salvează</button>
              <button type="button" className="button button-secondary" onClick={() => setEditing(null)}>Renunță</button></div>
          </form>
          : <div><strong>{item.code}</strong> · {item.type === "PERCENT" ? `${item.value}%` : `${item.value} fix`} · {cabinName(item.cabinId)}{item.active ? "" : " · inactiv"}
            <p className="mt-1 text-sm text-stone-600">{window_(item)} · folosit {item.usedCount}{item.maxUses ? ` din ${item.maxUses}` : ""} ori</p>
            <div className="mt-3 text-sm"><button className="text-emerald-800 underline" onClick={() => setEditing(item.id)}>Editează</button></div></div>}
      </div>)}
    </article>
  </section>;
}
