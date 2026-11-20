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
    {/*one list of photos: a snapping strip beside the big image on a phone, a mosaic column from 1024px*/}
    <div className="gallery">
      <div className="gallery-main">
        <Image src={ordered[selected].url} alt={t("gallery.alt", { name, n: selected + 1 })} fill unoptimized priority className="object-cover" />
      </div>
      {ordered.length > 1 && <div className="gallery-strip" role="group" aria-label={t("gallery.label")}>
        {ordered.map((photo, index) => <button key={photo.id} type="button" onClick={() => setSelected(index)}
          className="gallery-thumb" aria-label={t("gallery.photo", { n: index + 1 })} aria-pressed={selected === index}>
          <Image src={photo.url} alt="" fill unoptimized className="object-cover" />
        </button>)}
      </div>}
    </div>
    {ordered.length > 1 && <p className="gallery-count mt-2">{t("gallery.counter", { n: selected + 1, total: ordered.length })}</p>}
  </div>;
}
