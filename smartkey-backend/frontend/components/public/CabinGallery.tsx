"use client";

import Image from "next/image";
import { useState } from "react";

export function CabinGallery({ name, photos }: { name: string; photos: { id: string; url: string; order: number }[] }) {
  const ordered = [...photos].sort((a, b) => a.order - b.order);
  const [selected, setSelected] = useState(0);
  if (ordered.length === 0) return <div className="flex aspect-[16/9] items-center justify-center rounded-2xl bg-stone-200 text-stone-500">Fotografiile nu sunt disponibile.</div>;
  return <div>
    <div className="relative aspect-[16/9] overflow-hidden rounded-2xl bg-stone-200">
      <Image src={ordered[selected].url} alt={`${name}, fotografie ${selected + 1}`} fill unoptimized priority className="object-cover" />
    </div>
    {ordered.length > 1 && <div className="mt-3 flex gap-3 overflow-x-auto" aria-label="Galerie foto">
      {ordered.map((photo, index) => <button key={photo.id} onClick={() => setSelected(index)} className={`relative h-20 w-28 shrink-0 overflow-hidden rounded-lg ${selected === index ? "ring-2 ring-emerald-800" : "opacity-70"}`} aria-label={`Fotografia ${index + 1}`} aria-pressed={selected === index}>
        <Image src={photo.url} alt="" fill unoptimized className="object-cover" />
      </button>)}
    </div>}
  </div>;
}
