"use client";

import { useState } from "react";
import { intlLocale } from "../../lib/i18n";
import { useLocale, useT } from "../../lib/i18n/context";
import { StatusBadge } from "../ui/StatusBadge";
import { AccessCodePanel } from "./AccessCodePanel";
import { AnonymizeReservationButton } from "./AnonymizeReservationButton";
import { ReservationDeviceState } from "./DeviceStateBadges";
import { OnlineCheckInInfo } from "./OnlineCheckInInfo";
import { PaymentPanel } from "./PaymentPanel";
import { ReservationHistoryPanel } from "./ReservationHistoryPanel";
import { ReservationPricePanel } from "./ReservationPricePanel";
import { StayTimeRequest, StayTimeRequestsPanel } from "./StayTimeRequestsPanel";
import { Field, Rows } from "./OwnerFormParts";
import type { Box, Reservation, Row } from "./owner-shared";

export function ReservationCard({ row, boxes, messages, stayRequests, request, onChanged, onError }: { row: Reservation; boxes: Box[]; messages: Row[]; stayRequests: StayTimeRequest[]; request: <T,>(path: string, init?: RequestInit) => Promise<T>; onChanged: () => Promise<void>; onError: (message: string) => void }) {
  const t = useT();
  const locale = useLocale();
  const [reason, setReason] = useState("");
  const [note, setNote] = useState(row.ownerNote ?? "");
  const [editing, setEditing] = useState(false);
  const [guestName, setGuestName] = useState(row.guestName);
  const [guestEmail, setGuestEmail] = useState(row.guestEmail);
  const [guestCount, setGuestCount] = useState(String(row.guestCount));
  const [checkIn, setCheckIn] = useState(new Date(row.checkIn).toISOString().slice(0, 16));
  const [checkOut, setCheckOut] = useState(new Date(row.checkOut).toISOString().slice(0, 16));
  const [deviceEvents, setDeviceEvents] = useState<Row[]>([]);
  const reservationBox = boxes.find((box) => box.slots.some((slot) => slot.cabinId === row.cabinId));
  const reservationSlot = reservationBox?.slots.find((slot) => slot.cabinId === row.cabinId);
  const reservationMessages = messages.filter((message) => message.reservationId === row.id);
  async function post(path: string, body?: unknown) {
    try { await request(path, { method: path.endsWith("/note") ? "PUT" : "POST", body: body === undefined ? undefined : JSON.stringify(body) }); await onChanged(); }
    catch (e) { onError(e instanceof Error ? e.message : t("owner.failed")); }
  }
  async function loadReservationEvents() {
    if (!reservationBox) return;
    try {
      const rows = await request<Row[]>(`key-boxes/${reservationBox.id}/events?limit=100`);
      const slotNumber = reservationBox.slots.find((slot) => slot.cabinId === row.cabinId)?.slotNumber;
      setDeviceEvents(rows.filter((event) => Number(event.slotNumber) === slotNumber));
    } catch (error) { onError(error instanceof Error ? error.message : t("owner.rc.eventsFailed")); }
  }
  return <details className="rounded-xl border border-stone-200 p-4"><summary className="cursor-pointer"><span className="font-bold">{row.guestName}</span><span className="ml-2 text-sm text-stone-500">{row.cabinName} · {new Date(row.checkIn).toLocaleDateString(intlLocale(locale))} – {new Date(row.checkOut).toLocaleDateString(intlLocale(locale))}</span><span className="ml-2"><StatusBadge kind="reservation" status={row.status} /></span></summary><div className="mt-3 grid gap-3 text-sm sm:grid-cols-2"><p>{t("owner.rc.emailLine", { email: row.guestEmail, count: row.guestCount })}</p><p className="flex flex-wrap items-center gap-2"><span>{t("owner.rc.payment")}</span><StatusBadge kind="payment" status={row.paymentStatus} /><span>· {row.totalPrice ?? t("owner.rc.noPrice")} {row.currency ?? ""}</span></p>{["PENDING", "CONFIRMED"].includes(row.status) && <div className="sm:col-span-2"><button className="text-emerald-800 underline" onClick={() => setEditing(!editing)}>{editing ? t("owner.rc.closeEdit") : t("owner.rc.edit")}</button>{editing && <form className="mt-3 grid gap-3 sm:grid-cols-2" onSubmit={async (event) => { event.preventDefault(); try { await request(`reservations/${row.id}`, { method: "PUT", body: JSON.stringify({ guestName, guestEmail, guestCount: Number(guestCount), checkIn: new Date(checkIn).toISOString(), checkOut: new Date(checkOut).toISOString() }) }); setEditing(false); await onChanged(); } catch (e) { onError(e instanceof Error ? e.message : t("owner.rc.updateFailed")); } }}><Field name={`guest-${row.id}`} label={t("owner.cf.name")} value={guestName} onChange={setGuestName} /><Field name={`email-${row.id}`} label={t("owner.tc.email")} type="email" value={guestEmail} onChange={setGuestEmail} /><Field name={`count-${row.id}`} label={t("owner.rc.guests")} type="number" min="1" value={guestCount} onChange={setGuestCount} /><Field name={`in-${row.id}`} label="Check-in" type="datetime-local" value={checkIn} onChange={setCheckIn} /><Field name={`out-${row.id}`} label="Check-out" type="datetime-local" value={checkOut} onChange={setCheckOut} /><button className="button sm:col-span-2">{t("owner.rc.saveChanges")}</button></form>}</div>}<div className="sm:col-span-2"><label className="field"><span>{t("owner.c.note")}</span><textarea value={note} onChange={(e) => setNote(e.target.value)} maxLength={2000} /></label><button className="button button-secondary mt-2" onClick={() => void post(`reservations/${row.id}/note`, { note })}>{t("owner.rc.saveNote")}</button></div>{row.status === "PENDING" && <><button className="button" onClick={() => void post(`reservations/${row.id}/confirm`)}>{t("owner.rc.confirm")}</button><div className="flex gap-2"><input aria-label={t("owner.rc.rejectAria")} className="min-w-0 flex-1 rounded-lg border p-2" value={reason} onChange={(e) => setReason(e.target.value)} placeholder={t("owner.rc.rejectPh")} /><button className="button" disabled={!reason.trim()} onClick={() => void post(`reservations/${row.id}/reject`, { reason })}>{t("owner.rc.reject")}</button></div></>}{["CONFIRMED", "CHECKED_IN", "OVERDUE", "PENDING"].includes(row.status) && <div className="flex gap-2 sm:col-span-2"><input aria-label={t("owner.rc.cancelAria")} className="min-w-0 flex-1 rounded-lg border p-2" value={reason} onChange={(e) => setReason(e.target.value)} placeholder={t("owner.rc.cancelPh")} /><button className="button button-secondary" disabled={!reason.trim()} onClick={() => void post(`reservations/${row.id}/cancel`, { reason })}>{t("owner.rc.cancel")}</button></div>}<div className="sm:col-span-2"><h3 className="font-bold">{t("owner.rc.messageLog")}</h3><Rows rows={reservationMessages as unknown as Row[]} empty={t("owner.rc.noMessages")} fields={["type", "status", "scheduledAt", "sentAt", "attempts", "lastError"]} /></div>{reservationBox && <ReservationDeviceState online={reservationBox.online} firmwareVersion={reservationBox.firmwareVersion} keyState={reservationSlot?.keyState} doorState={reservationSlot?.doorState} />}{reservationBox && <div className="sm:col-span-2"><h3 className="font-bold">{t("owner.rc.keyHistory")}</h3><button className="mt-2 text-sm text-emerald-800 underline" onClick={() => void loadReservationEvents()}>{t("owner.rc.loadEvents")}</button><Rows rows={deviceEvents} empty={t("owner.rc.noEvents")} fields={["type", "occurredAt", "slotNumber", "detail"]} /></div>}{["CONFIRMED", "CHECKED_IN", "OVERDUE"].includes(row.status) && <AccessCodePanel reservationId={row.id} status={row.status} request={request} />}{stayRequests.length > 0 && <div className="sm:col-span-2"><h3 className="font-bold">{t("owner.rc.stayRequests")}</h3><StayTimeRequestsPanel requests={stayRequests} request={request} onChanged={onChanged} onError={onError} /></div>}<div className="sm:col-span-2"><ReservationPricePanel reservation={row} request={request} onChanged={onChanged} /></div><PaymentPanel reservation={row} request={request} onChanged={onChanged} /><ReservationHistoryPanel reservationId={row.id} request={request} /><OnlineCheckInInfo reservationId={row.id} status={row.status} anonymized={row.anonymized} request={request} /><AnonymizeReservationButton reservationId={row.id} status={row.status} anonymized={row.anonymized} request={request} onChanged={onChanged} onError={onError} /></div></details>;
}
