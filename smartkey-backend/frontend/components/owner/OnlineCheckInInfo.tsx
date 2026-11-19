"use client";

import { useEffect, useState } from "react";

type Request = <T,>(path: string, init?: RequestInit) => Promise<T>;
type CheckIn = { estimatedArrivalTime: string; vehiclePlate: string | null; completedAt: string };

const ACTIVE = ["CONFIRMED", "CHECKED_IN", "OVERDUE", "CHECKED_OUT"];

//shows whether the guest completed the online check-in, nothing is shown for a request or a cancelled stay
export function OnlineCheckInInfo({ reservationId, status, anonymized, request }: {
  reservationId: string; status: string; anonymized?: boolean; request: Request;
}) {
  const [checkIn, setCheckIn] = useState<CheckIn | null>(null);
  const visible = ACTIVE.includes(status) && !anonymized;

  useEffect(() => {
    if (!visible) return;
    let active = true;
    request<CheckIn | undefined>(`reservations/${reservationId}/check-in`)
      .then((result) => { if (active) setCheckIn(result ?? null); })
      .catch(() => { if (active) setCheckIn(null); });
    return () => { active = false; };
  }, [reservationId, request, visible]);

  if (!visible) return null;
  return <p className="sm:col-span-2">Check-in online: {checkIn
    ? `completat · sosire estimată ${checkIn.estimatedArrivalTime.slice(0, 5)}${checkIn.vehiclePlate ? ` · auto ${checkIn.vehiclePlate}` : ""}`
    : "necompletat"}</p>;
}
