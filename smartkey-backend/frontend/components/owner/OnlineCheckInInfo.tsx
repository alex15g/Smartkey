"use client";

import { useEffect, useState } from "react";
import { useT } from "../../lib/i18n/context";

type Request = <T,>(path: string, init?: RequestInit) => Promise<T>;
type CheckIn = { estimatedArrivalTime: string; vehiclePlate: string | null; completedAt: string };

const ACTIVE = ["CONFIRMED", "CHECKED_IN", "OVERDUE", "CHECKED_OUT"];

//shows whether the guest completed the online check-in, nothing is shown for a request or a cancelled stay
export function OnlineCheckInInfo({ reservationId, status, anonymized, request }: {
  reservationId: string; status: string; anonymized?: boolean; request: Request;
}) {
  const t = useT();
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
  return <p className="sm:col-span-2">{t("owner.oc.line", { state: checkIn
    ? t("owner.oc.done", { time: checkIn.estimatedArrivalTime.slice(0, 5) }) + (checkIn.vehiclePlate ? t("owner.oc.plate", { plate: checkIn.vehiclePlate }) : "")
    : t("owner.oc.missing") })}</p>;
}
