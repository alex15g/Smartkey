"use client";

import Image from "next/image";
import { useState } from "react";
import { useT } from "@/lib/i18n/context";

export function CabinGallery({ name, photos }: { name: string; photos: { id: string; url: string; order: number }[] }) {
  const t = useT();
  const ordered = [...photos].sort((a, b) => a.order - b.order);
  const [selected, setSelected] = useState(0);
  if (ordered.length === 0) return <div className="flex aspect-[16/9] items-center justify-center rounded-2xl bg-stone-200 text-stone-500">{t("gallery.none")}</div>;
  return <div>
    <div className="relative aspect-[16/9] overflow-hidden rounded-2xl bg-stone-200">
      <Image src={ordered[selected].url} alt={t("gallery.alt", { name, n: selected + 1 })} fill unoptimized priority className="object-cover" />
    </div>
    {ordered.length > 1 && <div className="mt-3 flex gap-3 overflow-x-auto" aria-label={t("gallery.label")}>
      {ordered.map((photo, index) => <button key={photo.id} type="button" onClick={() => setSelected(index)} className={`relative h-20 w-28 shrink-0 overflow-hidden rounded-lg transition-opacity ${selected === index ? "ring-2 ring-emerald-800" : "opacity-70 hover:opacity-100"}`} aria-label={t("gallery.photo", { n: index + 1 })} aria-pressed={selected === index}>
        <Image src={photo.url} alt="" fill unoptimized className="object-cover" />
      </button>)}
    </div>}
  </div>;
}
