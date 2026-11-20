import { browserLocale, translate } from "../i18n";
import type { Availability, GuestCheckIn, GuestReservation, GuestStayTimeRequest, PriceQuote, PublicCabin, PublicProperty, ReservationCreated } from "./types";

export class ApiError extends Error {
  constructor(message: string, readonly status: number) {
    super(message);
    this.name = "ApiError";
  }
}

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const response = await fetch(`/api${path}`, { ...init, cache: "no-store", headers: {
    ...(init?.body ? { "Content-Type": "application/json" } : {}),
    ...init?.headers,
  } });
  if (!response.ok) {
    let message = translate(browserLocale(), "api.failed");
    try {
      const body = await response.json() as { detail?: string; message?: string };
      message = body.detail ?? body.message ?? message;
    } catch {
      //the response may not contain json
    }
    throw new ApiError(message, response.status);
  }
  if (response.status === 204) return undefined as T;
  return response.json() as Promise<T>;
}

export function getProperty(slug: string) {
  return request<PublicProperty>(`/public/properties/${encodeURIComponent(slug)}`);
}

export function getCabin(slug: string, cabinId: string) {
  return request<PublicCabin>(`/public/properties/${encodeURIComponent(slug)}/cabins/${encodeURIComponent(cabinId)}`);
}

export function getCabins(slug: string) {
  return request<PublicCabin[]>(`/public/properties/${encodeURIComponent(slug)}/cabins`);
}

export function apiAvailability(slug: string, cabinId: string, from: string, to: string) {
  const query = new URLSearchParams({ from, to });
  return request<Availability>(`/public/properties/${encodeURIComponent(slug)}/cabins/${encodeURIComponent(cabinId)}/availability?${query}`);
}

export function searchCabins(slug: string, checkIn: string, checkOut: string, guests: number) {
  const query = new URLSearchParams({ checkIn, checkOut, guests: String(guests) });
  return request<PublicCabin[]>(`/public/properties/${encodeURIComponent(slug)}/search?${query}`);
}

export function getQuote(cabinId: string, checkIn: string, checkOut: string, guests: number,
  options: { extraIds?: string[]; coupon?: string } = {}) {
  const query = new URLSearchParams({ checkIn, checkOut, guests: String(guests) });
  if (options.extraIds?.length) query.set("extras", options.extraIds.join(","));
  if (options.coupon?.trim()) query.set("coupon", options.coupon.trim());
  return request<PriceQuote>(`/public/cabins/${encodeURIComponent(cabinId)}/quote?${query}`);
}

export function getGuestReservation(token: string) {
  return request<GuestReservation>(`/public/reservations/${encodeURIComponent(token)}`);
}

export function cancelGuestReservation(token: string) {
  return request<void>(`/public/reservations/${encodeURIComponent(token)}/cancel`, { method: "POST" });
}

export function requestGuestStayTime(token: string, body: { kind: string; time: string; note?: string }) {
  return request<GuestStayTimeRequest>(`/public/reservations/${encodeURIComponent(token)}/stay-time-requests`, {
    method: "POST",
    body: JSON.stringify(body),
  });
}

export function submitGuestCheckIn(token: string, body: { estimatedArrivalTime: string; vehiclePlate?: string; rulesAccepted: boolean }) {
  return request<GuestCheckIn>(`/public/reservations/${encodeURIComponent(token)}/check-in`, {
    method: "POST",
    body: JSON.stringify(body),
  });
}

export function createReservation(body: Record<string, unknown>, idempotencyKey: string) {
  return request<ReservationCreated>("/reservations", {
    method: "POST",
    headers: { "Idempotency-Key": idempotencyKey },
    body: JSON.stringify(body),
  });
}

export async function serverGet<T>(path: string): Promise<T> {
  const base = process.env.SMARTKEY_API_URL ?? "http://localhost:8080";
  const response = await fetch(`${base}/api${path}`, { cache: "no-store" });
  if (!response.ok) throw new ApiError("Pagina nu este disponibilă momentan.", response.status);
  return response.json() as Promise<T>;
}
