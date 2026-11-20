import type { FormEvent } from "react";
import type { OwnerCabin } from "./CabinForms";
import type { KeyBox } from "./KeyBoxPanel";
import type { OwnerProperty } from "./PropertyProfileForm";
import type { OwnerCalendarReservation } from "../../lib/use-owner-calendar-data";

export type Cabin = OwnerCabin;
export type Reservation = OwnerCalendarReservation;
export type Property = OwnerProperty;
export type Box = KeyBox;
export type Block = { id: string; cabinId: string; startAt: string; endAt: string; reason: string };
export type Hold = { id: string; cabinId: string; startAt: string; endAt: string; expiresAt: string; reason: string };
export type Feed = { id: string; cabinId: string; enabled: boolean; lastSyncedAt?: string; nextSyncAt?: string; lastErrorCategory?: string };
export type Photo = { id: string; url?: string; sortOrder: number; altText?: string };
export type Season = { id: string; name: string; startDate: string; endDate: string; nightPrice: number; weekendNightPrice?: number; minNights?: number };
export type Row = Record<string, unknown>;
export type AvailabilityResult = { cabinName: string; checkIn: string; checkOut: string; reservations: Reservation[]; blocks: Block[]; holds: Hold[]; events: Row[] };
export type Expense = { id: string; cabinId: string; cabinName?: string; category: string; description?: string; amount: number; currency: string; spentAt: string };
export type CleaningTask = { id: string; cabinId: string; cabinName: string; guestName: string; status: string; scheduledAt: string; ownerNote?: string };
export type MaintenanceTicket = { id: string; cabinId: string; cabinName: string; title: string; category: string; description?: string; status: string; cost?: number; currency: string; openedAt: string; contactId?: string | null };
export type OwnerNotification = { id: string; category: string; title: string; body: string; entityType: string; entityId: string; createdAt: string; readAt?: string; emailStatus: string };
export type OwnerNotificationPage = { items: OwnerNotification[]; unreadCount: number };

export type OwnerRequest = <T,>(path: string, init?: RequestInit) => Promise<T>;

//shared data and helpers the shell hands to every section
export type OwnerContext = {
  accessToken: string;
  request: OwnerRequest;
  cabins: Cabin[];
  property: Property | null;
  selectedCabin: string;
  from: string;
  to: string;
  setFrom: (value: string) => void;
  setTo: (value: string) => void;
  setError: (message: string) => void;
  setNotice: (message: string) => void;
  run: <T = unknown>(path: string, method?: string, body?: unknown) => Promise<T | undefined>;
  act: (event: FormEvent<HTMLFormElement>, path: string, method: string, read: (data: FormData) => unknown) => Promise<void>;
  selectedRangeQuery: (extra?: Record<string, string>) => string | null;
  load: () => Promise<void>;
  refreshReservations: () => Promise<void>;
  refreshOverview: () => Promise<void>;
};

export const today = new Date().toISOString().slice(0, 10);
export const nextMonth = new Date(Date.now() + 31 * 86400000).toISOString().slice(0, 10);
