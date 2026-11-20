"use client";

import type { Dispatch, SetStateAction } from "react";
import { useT } from "../../lib/i18n/context";
import { CabinForm, CabinPhotoUpload } from "./CabinForms";
import { OwnerPhoto } from "./OwnerPhoto";
import type { Cabin, OwnerContext, Photo } from "./owner-shared";

type Props = { ctx: OwnerContext; photos: Photo[]; setPhotos: Dispatch<SetStateAction<Photo[]>>; setCabins: Dispatch<SetStateAction<Cabin[]>>; setSelectedCabin: (cabinId: string) => void };

export function CabinsSection({ ctx, photos, setPhotos, setCabins, setSelectedCabin }: Props) {
  const { request, cabins, selectedCabin, run, load, refreshOverview } = ctx;
  const t = useT();

  async function uploadPhoto(file: File) {
    if (!selectedCabin) throw new Error(t("owner.cs.selectFirst"));
    const body = new FormData(); body.set("file", file);
    await request(`cabins/${selectedCabin}/images`, { method: "POST", body });
    setPhotos(await request<Photo[]>(`cabins/${selectedCabin}/images`));
  }

  async function createCabin(body: Omit<Cabin, "id" | "active">) {
    const created = await request<Cabin>("cabins", { method: "POST", body: JSON.stringify(body) });
    setCabins(await request<Cabin[]>("cabins"));
    setSelectedCabin(created.id);
    await refreshOverview();
  }

  async function updateCabin(cabinId: string, body: Omit<Cabin, "id" | "active">) {
    const saved = await request<Cabin>(`cabins/${cabinId}`, { method: "PUT", body: JSON.stringify(body) });
    setCabins((current) => current.map((item) => item.id === saved.id ? saved : item));
  }

  async function savePhotosOrder() {
    await run(`cabins/${selectedCabin}/images/order`, "PUT", { photoIds: photos.map((photo) => photo.id) });
  }

  return <section className="mt-6 grid gap-5"><div className="grid gap-5 lg:grid-cols-2"><CabinForm onSave={createCabin} /><article className="card p-5"><h2 className="text-lg font-bold">{t("owner.cs.yourCabins")}</h2><label className="field mt-3"><span>{t("owner.cs.selectForPhotos")}</span><select value={selectedCabin} onChange={(e) => setSelectedCabin(e.target.value)}>{cabins.map((c) => <option key={c.id} value={c.id}>{c.name}{c.active ? "" : t("owner.cs.inactiveSuffix")}</option>)}</select></label><div className="mt-4 grid gap-2">{cabins.map((cabin) => <div key={cabin.id} className="flex items-center justify-between rounded-xl bg-stone-50 p-3"><div><strong>{cabin.name}</strong><p className="text-sm text-stone-500">{t("owner.cs.capacityLine", { capacity: cabin.capacity, state: cabin.active ? t("owner.cs.active") : t("owner.cs.inactive") })}</p></div><div className="flex gap-3 text-sm"><button className="text-emerald-800 underline" onClick={() => setSelectedCabin(cabin.id)}>{t("owner.cs.manage")}</button>{cabin.active && <button className="text-red-700 underline" onClick={() => void run(`cabins/${cabin.id}/deactivate`, "POST").then(load)}>{t("owner.cs.deactivate")}</button>}</div></div>)}</div></article></div>
      {selectedCabin && <><CabinForm key={selectedCabin} cabin={cabins.find((cabin) => cabin.id === selectedCabin)} onSave={(body) => updateCabin(selectedCabin, body)} /><article className="card p-5"><h2 className="text-lg font-bold">{t("owner.cs.photosFor", { name: cabins.find((c) => c.id === selectedCabin)?.name ?? "" })}</h2><CabinPhotoUpload onUpload={uploadPhoto} /><p className="mt-2 text-xs text-stone-500">{t("owner.cs.photoHint")}</p><div className="mt-4 grid gap-3 sm:grid-cols-2 lg:grid-cols-4">{photos.map((photo, index) => <div key={photo.id} className="overflow-hidden rounded-xl border border-stone-200"><OwnerPhoto src={photo.url ?? `/api/cabins/${selectedCabin}/images/${photo.id}`} alt={photo.altText ?? t("owner.cs.photoAlt", { n: index + 1 })} /><div className="flex items-center justify-between p-2 text-sm"><span>#{index + 1}</span><span className="flex gap-2"><button aria-label={t("owner.cs.moveUp")} disabled={index === 0} onClick={() => setPhotos((all) => { const next = [...all]; [next[index - 1], next[index]] = [next[index], next[index - 1]]; return next; })}>↑</button><button aria-label={t("owner.cs.moveDown")} disabled={index === photos.length - 1} onClick={() => setPhotos((all) => { const next = [...all]; [next[index + 1], next[index]] = [next[index], next[index + 1]]; return next; })}>↓</button><button className="text-red-700" onClick={() => void run(`cabins/${selectedCabin}/images/${photo.id}`, "DELETE").then(() => setPhotos((all) => all.filter((entry) => entry.id !== photo.id)))}>{t("owner.c.deleteAction")}</button></span></div></div>)}</div>{photos.length > 0 && <button className="button button-secondary mt-4" onClick={() => void savePhotosOrder()}>{t("owner.cs.saveOrder")}</button>}</article></>}
    </section>;
}
