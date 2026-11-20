"use client";

import Image from "next/image";
import Link from "next/link";
import type { PublicCabin } from "@/lib/api/types";
import { useT } from "@/lib/i18n/context";

export function CabinCard({ cabin }: { cabin: PublicCabin }) {
  const t = useT();
  const image = cabin.photos[0]?.url;
  return <article className="card card-link flex flex-col">
    <Link href={`/p/${encodeURIComponent(cabin.propertySlug)}/cabins/${encodeURIComponent(cabin.id)}`} aria-label={t("cabinCard.view", { name: cabin.name })}>
      <div className="card-media relative aspect-[4/3] overflow-hidden bg-stone-200">
        {image ? <Image src={image} alt={cabin.name} fill unoptimized className="object-cover" /> : <div className="flex h-full items-center justify-center text-stone-500">{t("cabin.photoUnavailable")}</div>}
      </div>
    </Link>
    <div className="flex flex-1 flex-col p-5">
      <h2 className="font-display text-xl font-semibold text-emerald-950">{cabin.name}</h2><p className="mt-1 text-sm text-stone-600">{cabin.location}</p>
      <p className="mt-2 line-clamp-3 text-sm leading-6 text-stone-600">{cabin.description}</p>
      <p className="mt-4 text-sm font-semibold">{t("cabin.upTo", { count: cabin.capacity })}</p>
      <Link className="mt-5 font-bold text-emerald-900 underline decoration-emerald-300 underline-offset-4" href={`/p/${encodeURIComponent(cabin.propertySlug)}/cabins/${encodeURIComponent(cabin.id)}`}>{t("cabinCard.details")}</Link>
    </div>
  </article>;
}
