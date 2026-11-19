"use client";

import Image from "next/image";
import Link from "next/link";
import type { PublicCabin } from "@/lib/api/types";
import { useT } from "@/lib/i18n/context";

export function CabinCard({ cabin }: { cabin: PublicCabin }) {
  const t = useT();
  const image = cabin.photos[0]?.url;
  return <article className="card flex flex-col">
    <Link href={`/p/${encodeURIComponent(cabin.propertySlug)}/cabins/${encodeURIComponent(cabin.id)}`} aria-label={t("cabinCard.view", { name: cabin.name })}>
      <div className="relative aspect-[4/3] bg-stone-200">
        {image ? <Image src={image} alt={cabin.name} fill unoptimized className="object-cover" /> : <div className="flex h-full items-center justify-center text-stone-500">{t("cabin.photoUnavailable")}</div>}
      </div>
    </Link>
    <div className="flex flex-1 flex-col p-5">
      <p className="eyebrow">{cabin.location}</p><h2 className="mt-2 text-xl font-bold text-emerald-950">{cabin.name}</h2>
      <p className="mt-2 line-clamp-3 text-sm leading-6 text-stone-600">{cabin.description}</p>
      <p className="mt-4 text-sm">{t("cabin.upTo", { count: cabin.capacity })}</p>
      <Link className="mt-5 font-bold text-emerald-900 underline decoration-emerald-300 underline-offset-4" href={`/p/${encodeURIComponent(cabin.propertySlug)}/cabins/${encodeURIComponent(cabin.id)}`}>{t("cabinCard.details")}</Link>
    </div>
  </article>;
}
