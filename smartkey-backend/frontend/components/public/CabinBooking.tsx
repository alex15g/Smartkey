"use client";

import { useState } from "react";
import { AvailabilityCalendar } from "@/components/public/AvailabilityCalendar";
import { ReservationForm } from "@/components/public/ReservationForm";
import type { PublicCabin, PublicExtra, PublicProperty } from "@/lib/api/types";
import type { StayRange } from "@/lib/stay-range";

export function CabinBooking({ property, cabin, extras = [], initialCheckIn, initialCheckOut, initialGuests }: {
  property: PublicProperty; cabin: PublicCabin; extras?: PublicExtra[]; initialCheckIn: string; initialCheckOut: string; initialGuests: number;
}) {
  const [dates, setDates] = useState<StayRange>({ checkIn: initialCheckIn, checkOut: initialCheckOut });
  return <div className="grid gap-6">
    <AvailabilityCalendar slug={property.slug} cabinId={cabin.id} timezone={cabin.timezone}
      checkIn={dates.checkIn} checkOut={dates.checkOut} onSelect={setDates} />
    <ReservationForm property={property} cabin={cabin} extras={extras} initialGuests={initialGuests} dates={dates} onDatesChange={setDates} />
  </div>;
}
