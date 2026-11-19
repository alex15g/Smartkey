"use client";

import { useState } from "react";
import { AvailabilityCalendar } from "@/components/public/AvailabilityCalendar";
import { ReservationForm } from "@/components/public/ReservationForm";
import type { PublicCabin, PublicProperty } from "@/lib/api/types";
import type { StayRange } from "@/lib/stay-range";

export function CabinBooking({ property, cabin, initialCheckIn, initialCheckOut, initialGuests }: {
  property: PublicProperty; cabin: PublicCabin; initialCheckIn: string; initialCheckOut: string; initialGuests: number;
}) {
  const [dates, setDates] = useState<StayRange>({ checkIn: initialCheckIn, checkOut: initialCheckOut });
  return <div className="grid gap-6">
    <AvailabilityCalendar slug={property.slug} cabinId={cabin.id} timezone={cabin.timezone}
      checkIn={dates.checkIn} checkOut={dates.checkOut} onSelect={setDates} />
    <ReservationForm property={property} cabin={cabin} initialGuests={initialGuests} dates={dates} onDatesChange={setDates} />
  </div>;
}
