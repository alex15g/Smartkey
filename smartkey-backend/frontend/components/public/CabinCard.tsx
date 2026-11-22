"use client";

import Image from "next/image";
import Link from "next/link";
import { FacilityIcon } from "@/components/public/FacilityIcon";
import type { PublicCabin } from "@/lib/api/types";
import { money } from "@/lib/booking";
import { useLocale, useT } from "@/lib/i18n/context";

const SHOWN_FACILITIES = 3;

//headingLevel lets a page keep its own outline, the card is an h2 on its own list and an h3 under a section
export function CabinCard({ cabin, headingLevel = 2 }: { cabin: PublicCabin; headingLevel?: 2 | 3 }) {
  const t = useT();
  const locale = useLocale();
  const hasStartingPrice = typeof cabin.startingPricePerNight === "number" && cabin.startingPricePerNight > 0 && Boolean(cabin.startingPriceCurrency);
  const image = cabin.photos[0]?.url;
  const href = `/p/${encodeURIComponent(cabin.propertySlug)}/cabins/${encodeURIComponent(cabin.id)}`;
  const Heading = headingLevel === 3 ? "h3" : "h2";
  const facilities = cabin.facilities.slice(0, SHOWN_FACILITIES);
  return <article className="card card-link flex flex-col">
    <Link href={href} aria-label={t("cabinCard.view", { name: cabin.name })}>
      <div className="card-media relative aspect-[4/3] overflow-hidden bg-stone-200">
        {image ? <Image src={image} alt={cabin.name} fill unoptimized className="object-cover" /> : <div className="flex h-full items-center justify-center text-stone-500">{t("cabin.photoUnavailable")}</div>}
      </div>
    </Link>
    <div className="flex flex-1 flex-col p-5">
      <Heading className="font-display text-xl font-semibold text-emerald-950">{cabin.name}</Heading>
      <p className="mt-1 text-sm text-stone-600">{cabin.location}</p>
      <p className="mt-2 line-clamp-3 text-sm leading-6 text-stone-600">{cabin.description}</p>
      {facilities.length > 0 && <ul className="mt-3 flex flex-wrap gap-x-4 gap-y-1 text-sm text-stone-700">
        {facilities.map((facility) => <li key={facility} className="flex items-center gap-1.5"><FacilityIcon facility={facility} />{facility}</li>)}
      </ul>}
      <p className="mt-3 text-sm font-semibold">{t("cabin.upTo", { count: cabin.capacity })}</p>
      {hasStartingPrice && <p className="mt-1 text-sm font-semibold text-emerald-900" data-testid="cabin-starting-price">{t("cabinCard.from", { price: money(cabin.startingPricePerNight as number, cabin.startingPriceCurrency as string, locale) })}</p>}
      <Link className="mt-5 font-bold text-emerald-900 underline decoration-emerald-300 underline-offset-4" href={href}>{t("cabinCard.details")}</Link>
    </div>
  </article>;
}
