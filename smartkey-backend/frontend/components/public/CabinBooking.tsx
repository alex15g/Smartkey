"use client";

import { useState } from "react";
import { AvailabilityCalendar } from "@/components/public/AvailabilityCalendar";
import { ReservationForm } from "@/components/public/ReservationForm";
import type { PriceQuote, PublicCabin, PublicExtra, PublicProperty } from "@/lib/api/types";
import { formatStayDate, money, nightsBetween } from "@/lib/booking";
import { useLocale, useT } from "@/lib/i18n/context";
import type { StayRange } from "@/lib/stay-range";

export function CabinBooking({ property, cabin, extras = [], initialCheckIn, initialCheckOut, initialGuests }: {
  property: PublicProperty; cabin: PublicCabin; extras?: PublicExtra[]; initialCheckIn: string; initialCheckOut: string; initialGuests: number;
}) {
  const t = useT();
  const locale = useLocale();
  const [dates, setDates] = useState<StayRange>({ checkIn: initialCheckIn, checkOut: initialCheckOut });
  const [quote, setQuote] = useState<PriceQuote | null>(null);
  const nights = nightsBetween(dates.checkIn, dates.checkOut);

  return <div className="grid gap-6">
    {/*a short reminder of the chosen stay, kept in view on a wide screen while the form scrolls*/}
    <section className="booking-summary card p-4" aria-label={t("form.summaryLabel")}>
      <div className="booking-summary-row">
        <p className="font-bold">{nights > 0
          ? `${formatStayDate(`${dates.checkIn}T12:00:00Z`, "UTC", locale)} – ${formatStayDate(`${dates.checkOut}T12:00:00Z`, "UTC", locale)}`
          : t("form.pickDates")}</p>
        {nights > 0 && <p className="text-sm text-stone-600">{t("form.nights", { count: nights })}</p>}
      </div>
      {quote && <div className="booking-summary-row mt-2">
        <p className="text-sm text-stone-600">{t("form.total")}</p>
        <p className="font-display text-xl font-semibold text-emerald-950">{money(quote.total, quote.currency, locale)}</p>
      </div>}
      <a className="button button-secondary mt-3 w-full" href="#rezervare">{t("form.goToForm")}</a>
    </section>
    <AvailabilityCalendar slug={property.slug} cabinId={cabin.id} timezone={cabin.timezone}
      checkIn={dates.checkIn} checkOut={dates.checkOut} onSelect={setDates} />
    <ReservationForm property={property} cabin={cabin} extras={extras} initialGuests={initialGuests}
      dates={dates} onDatesChange={setDates} onQuote={setQuote} />
  </div>;
}
