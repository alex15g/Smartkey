"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { calendarRangeInstants, calendarRangeQuery, isValidCalendarRange } from "./calendar-dates";

export type CalendarCabin = { id: string; name: string };
export type OwnerCalendarReservation = {
  id: string; cabinId: string; cabinName?: string; guestName: string; guestEmail: string; guestCount: number;
  checkIn: string; checkOut: string; status: string; source: string; totalPrice: number | null;
  currency: string | null; paymentStatus: string; ownerNote?: string; decisionReason?: string;
};
export type OwnerIcalEvent = {
  id: string; cabinId: string; startAt: string; endAt: string; summary: string; conflicted: boolean;
};

type CalendarRequest = <T,>(path: string) => Promise<T>;

export function useOwnerCalendarData({ cabins, from, to, timezone, request, onError }: {
  cabins: CalendarCabin[];
  from: string;
  to: string;
  timezone: string;
  request: CalendarRequest;
  onError: (message: string) => void;
}) {
  const [reservations, setReservations] = useState<OwnerCalendarReservation[]>([]);
  const [icalEvents, setIcalEvents] = useState<OwnerIcalEvent[]>([]);
  const [loading, setLoading] = useState(false);
  const generation = useRef(0);

  const refresh = useCallback(async () => {
    const currentGeneration = ++generation.current;
    if (!timezone || !cabins.length || !isValidCalendarRange(from, to)) {
      setReservations([]);
      setIcalEvents([]);
      setLoading(false);
      return;
    }

    const reservationRequests = cabins.map((cabin) => {
      const query = calendarRangeQuery(from, to, timezone, { cabinId: cabin.id });
      return request<OwnerCalendarReservation[]>(`reservations?${query}`);
    });
    const eventQuery = calendarRangeQuery(from, to, timezone);
    setLoading(true);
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
        onError(reason instanceof Error ? reason.message : "Calendarul nu a putut fi încărcat.");
      }
      throw reason;
    } finally {
      if (currentGeneration === generation.current) setLoading(false);
    }
  }, [cabins, from, onError, request, timezone, to]);

  useEffect(() => {
    if (!timezone || !cabins.length || !isValidCalendarRange(from, to)) {
      generation.current += 1;
      setReservations([]);
      setIcalEvents([]);
      setLoading(false);
      return;
    }
    void refresh().catch(() => undefined);
    return () => { generation.current += 1; };
  }, [cabins, from, refresh, timezone, to]);

  return { reservations, icalEvents, loading, refresh };
}
