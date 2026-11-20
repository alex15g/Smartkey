"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { calendarRangeQuery, isValidCalendarRange } from "./calendar-dates";
import { useT } from "./i18n/context";

export type CalendarCabin = { id: string; name: string };
export type OwnerCalendarReservation = {
  id: string; cabinId: string; cabinName?: string; guestName: string; guestEmail: string; guestCount: number;
  checkIn: string; checkOut: string; status: string; source: string; totalPrice: number | null;
  currency: string | null; paymentStatus: string; ownerNote?: string; decisionReason?: string;
  depositAmount?: number | null; depositDueAt?: string | null; balanceDueAt?: string | null;
  depositOverdue?: boolean; balanceOverdue?: boolean; paymentOverdue?: boolean; priceManuallySet?: boolean;
  cancellationPenaltyAmount?: number | null; cancellationPenaltyNote?: string | null; anonymized?: boolean;
};
export type OwnerIcalEvent = {
  id: string; cabinId: string; startAt: string; endAt: string; summary: string; conflicted: boolean;
};

type CalendarRequest = <T,>(path: string) => Promise<T>;

const NO_RESERVATIONS: OwnerCalendarReservation[] = [];
const NO_EVENTS: OwnerIcalEvent[] = [];

export function useOwnerCalendarData({ cabins, from, to, timezone, request, onError }: {
  cabins: CalendarCabin[];
  from: string;
  to: string;
  timezone: string;
  request: CalendarRequest;
  onError: (message: string) => void;
}) {
  const t = useT();
  const [reservations, setReservations] = useState<OwnerCalendarReservation[]>([]);
  const [icalEvents, setIcalEvents] = useState<OwnerIcalEvent[]>([]);
  //the request that finished last, loading is derived from it so no state changes before the first await
  const [settledKey, setSettledKey] = useState("");
  const generation = useRef(0);
  const requestKey = `${timezone}|${from}|${to}|${cabins.map((cabin) => cabin.id).join(",")}`;

  const refresh = useCallback(async () => {
    const currentGeneration = ++generation.current;
    //an unusable range is shown as an empty calendar by the return value below
    if (!timezone || !cabins.length || !isValidCalendarRange(from, to)) return;

    const reservationRequests = cabins.map((cabin) => {
      const query = calendarRangeQuery(from, to, timezone, { cabinId: cabin.id });
      return request<OwnerCalendarReservation[]>(`reservations?${query}`);
    });
    const eventQuery = calendarRangeQuery(from, to, timezone);
    try {
      const [reservationLists, eventRows] = await Promise.all([
        Promise.all(reservationRequests), request<OwnerIcalEvent[]>(`ical/events?${eventQuery}`),
      ]);
      if (currentGeneration !== generation.current) return;
      setReservations(reservationLists.flat().map((reservation) => ({
        ...reservation,
        cabinName: cabins.find((cabin) => cabin.id === reservation.cabinId)?.name,
      })).sort((left, right) => left.checkIn.localeCompare(right.checkIn)));
      setIcalEvents(eventRows);
    } catch (reason) {
      if (currentGeneration === generation.current) {
        onError(reason instanceof Error ? reason.message : t("owner.cal.loadFailed"));
      }
      throw reason;
    } finally {
      if (currentGeneration === generation.current) setSettledKey(requestKey);
    }
  }, [cabins, from, onError, request, requestKey, t, timezone, to]);

  //without a usable range the hook shows an empty calendar instead of clearing its state inside the effect
  const active = Boolean(timezone) && cabins.length > 0 && isValidCalendarRange(from, to);

  useEffect(() => {
    if (!active) {
      generation.current += 1;
      return;
    }
    void refresh().catch(() => undefined);
    return () => { generation.current += 1; };
  }, [active, refresh]);

  return {
    reservations: active ? reservations : NO_RESERVATIONS,
    icalEvents: active ? icalEvents : NO_EVENTS,
    loading: active && settledKey !== requestKey,
    refresh,
  };
}
