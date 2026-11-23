"use client";

import Image from "next/image";
import Link from "next/link";
import { FacilityIcon } from "@/components/public/FacilityIcon";
import type { PublicCabin } from "@/lib/api/types";
import { money } from "@/lib/booking";
import { useLocale, useT } from "@/lib/i18n/context";

const SHOWN_FACILITIES = 3;

export type StayTotal = { total: number; currency: string; nights: number };

//headingLevel lets a page keep its own outline, the card is an h2 on its own list and an h3 under a section
//stay carries the searched dates to the cabin page and its total, when the search could price it
export function CabinCard({ cabin, headingLevel = 2, stay, stayQuery = "", availabilityAction = false }: {
  cabin: PublicCabin; headingLevel?: 2 | 3; stay?: StayTotal | null; stayQuery?: string; availabilityAction?: boolean;
}) {
  const t = useT();
  const locale = useLocale();
  const hasStartingPrice = typeof cabin.startingPricePerNight === "number" && cabin.startingPricePerNight > 0 && Boolean(cabin.startingPriceCurrency);
  const image = cabin.photos[0]?.url;
  const href = `/p/${encodeURIComponent(cabin.propertySlug)}/cabins/${encodeURIComponent(cabin.id)}${stayQuery ? `?${stayQuery}` : ""}`;
  const Heading = headingLevel === 3 ? "h3" : "h2";
  const facilities = cabin.facilities.slice(0, SHOWN_FACILITIES);
  return <article className="card card-link cabin-card">
    <Link href={href} aria-label={t("cabinCard.view", { name: cabin.name })}>
      <div className="card-media relative aspect-[4/3] overflow-hidden bg-stone-200">
        {image ? <Image src={image} alt={cabin.name} fill unoptimized className="object-cover" /> : <div className="flex h-full items-center justify-center text-stone-500">{t("cabin.photoUnavailable")}</div>}
      </div>
    </Link>
    <div className="cabin-card-body">
      <Heading className="cabin-card-name">{cabin.name}</Heading>
      <p className="kicker mt-2">{cabin.location}</p>
      <p className="mt-3 line-clamp-2 text-sm leading-6 text-stone-600">{cabin.description}</p>
      {facilities.length > 0 && <ul className="mt-3 flex flex-wrap gap-x-4 gap-y-1 text-sm text-stone-700">
        {facilities.map((facility) => <li key={facility} className="flex items-center gap-1.5"><FacilityIcon facility={facility} />{facility}</li>)}
      </ul>}
      <div className="cabin-card-foot">
        <div className="cabin-card-row">
          <p className="text-stone-700">{t("cabin.upTo", { count: cabin.capacity })}</p>
          {hasStartingPrice && <p className="cabin-card-price" data-testid="cabin-starting-price">{t("cabinCard.from", { price: money(cabin.startingPricePerNight as number, cabin.startingPriceCurrency as string, locale) })}</p>}
        </div>
        {stay && stay.total > 0 && <p className="cabin-card-total mt-3" data-testid="cabin-stay-total">
          {stay.nights === 1 ? t("cabinCard.totalOne", { price: money(stay.total, stay.currency, locale) })
            : t("cabinCard.total", { price: money(stay.total, stay.currency, locale), nights: stay.nights })}</p>}
        {availabilityAction
          ? <Link className="button mt-5 w-full" href={href}>{t("cabinCard.availability")}</Link>
          : <Link className="text-link mt-4 inline-flex min-h-11 items-center" href={href}>{t("cabinCard.details")}</Link>}
      </div>
    </div>
  </article>;
}
