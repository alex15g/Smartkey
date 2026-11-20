"use client";

import { useState } from "react";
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
    catch (e) { onError(e instanceof Error ? e.message : "Operațiunea nu a reușit."); }
  }
  async function loadReservationEvents() {
    if (!reservationBox) return;
    try {
      const rows = await request<Row[]>(`key-boxes/${reservationBox.id}/events?limit=100`);
      const slotNumber = reservationBox.slots.find((slot) => slot.cabinId === row.cabinId)?.slotNumber;
      setDeviceEvents(rows.filter((event) => Number(event.slotNumber) === slotNumber));
    } catch (error) { onError(error instanceof Error ? error.message : "Evenimentele nu s-au putut încărca."); }
  }
  return <details className="rounded-xl border border-stone-200 p-4"><summary className="cursor-pointer"><span className="font-bold">{row.guestName}</span><span className="ml-2 text-sm text-stone-500">{row.cabinName} · {new Date(row.checkIn).toLocaleDateString("ro-RO")} – {new Date(row.checkOut).toLocaleDateString("ro-RO")}</span><span className="ml-2"><StatusBadge kind="reservation" status={row.status} /></span></summary><div className="mt-3 grid gap-3 text-sm sm:grid-cols-2"><p>Email: {row.guestEmail} · Oaspeți: {row.guestCount}</p><p className="flex flex-wrap items-center gap-2"><span>Plată:</span><StatusBadge kind="payment" status={row.paymentStatus} /><span>· {row.totalPrice ?? "Preț necalculat"} {row.currency ?? ""}</span></p>{["PENDING", "CONFIRMED"].includes(row.status) && <div className="sm:col-span-2"><button className="text-emerald-800 underline" onClick={() => setEditing(!editing)}>{editing ? "Închide editarea" : "Editează rezervarea"}</button>{editing && <form className="mt-3 grid gap-3 sm:grid-cols-2" onSubmit={async (event) => { event.preventDefault(); try { await request(`reservations/${row.id}`, { method: "PUT", body: JSON.stringify({ guestName, guestEmail, guestCount: Number(guestCount), checkIn: new Date(checkIn).toISOString(), checkOut: new Date(checkOut).toISOString() }) }); setEditing(false); await onChanged(); } catch (e) { onError(e instanceof Error ? e.message : "Modificarea nu a reușit."); } }}><Field name={`guest-${row.id}`} label="Nume" value={guestName} onChange={setGuestName} /><Field name={`email-${row.id}`} label="Email" type="email" value={guestEmail} onChange={setGuestEmail} /><Field name={`count-${row.id}`} label="Oaspeți" type="number" min="1" value={guestCount} onChange={setGuestCount} /><Field name={`in-${row.id}`} label="Check-in" type="datetime-local" value={checkIn} onChange={setCheckIn} /><Field name={`out-${row.id}`} label="Check-out" type="datetime-local" value={checkOut} onChange={setCheckOut} /><button className="button sm:col-span-2">Salvează modificările</button></form>}</div>}<div className="sm:col-span-2"><label className="field"><span>Notă internă</span><textarea value={note} onChange={(e) => setNote(e.target.value)} maxLength={2000} /></label><button className="button button-secondary mt-2" onClick={() => void post(`reservations/${row.id}/note`, { note })}>Salvează nota</button></div>{row.status === "PENDING" && <><button className="button" onClick={() => void post(`reservations/${row.id}/confirm`)}>Confirmă</button><div className="flex gap-2"><input aria-label="Motivul refuzului" className="min-w-0 flex-1 rounded-lg border p-2" value={reason} onChange={(e) => setReason(e.target.value)} placeholder="Motiv refuz" /><button className="button" disabled={!reason.trim()} onClick={() => void post(`reservations/${row.id}/reject`, { reason })}>Refuză</button></div></>}{["CONFIRMED", "CHECKED_IN", "OVERDUE", "PENDING"].includes(row.status) && <div className="flex gap-2 sm:col-span-2"><input aria-label="Motivul anulării" className="min-w-0 flex-1 rounded-lg border p-2" value={reason} onChange={(e) => setReason(e.target.value)} placeholder="Motiv anulare" /><button className="button button-secondary" disabled={!reason.trim()} onClick={() => void post(`reservations/${row.id}/cancel`, { reason })}>Anulează rezervarea</button></div>}<div className="sm:col-span-2"><h3 className="font-bold">Jurnal mesaje trimise</h3><Rows rows={reservationMessages as unknown as Row[]} empty="Nu există mesaje programate sau trimise pentru rezervarea aceasta." fields={["type", "status", "scheduledAt", "sentAt", "attempts", "lastError"]} /></div>{reservationBox && <ReservationDeviceState online={reservationBox.online} firmwareVersion={reservationBox.firmwareVersion} keyState={reservationSlot?.keyState} doorState={reservationSlot?.doorState} />}{reservationBox && <div className="sm:col-span-2"><h3 className="font-bold">Istoricul cheii și al ușii</h3><button className="mt-2 text-sm text-emerald-800 underline" onClick={() => void loadReservationEvents()}>Încarcă evenimentele dispozitivului</button><Rows rows={deviceEvents} empty="Nu au fost încărcate evenimente pentru compartimentul rezervarii." fields={["type", "occurredAt", "slotNumber", "detail"]} /></div>}{["CONFIRMED", "CHECKED_IN", "OVERDUE"].includes(row.status) && <AccessCodePanel reservationId={row.id} status={row.status} request={request} />}{stayRequests.length > 0 && <div className="sm:col-span-2"><h3 className="font-bold">Cereri de check-in / check-out</h3><StayTimeRequestsPanel requests={stayRequests} request={request} onChanged={onChanged} onError={onError} /></div>}<div className="sm:col-span-2"><ReservationPricePanel reservation={row} request={request} onChanged={onChanged} /></div><PaymentPanel reservation={row} request={request} onChanged={onChanged} /><ReservationHistoryPanel reservationId={row.id} request={request} /><OnlineCheckInInfo reservationId={row.id} status={row.status} anonymized={row.anonymized} request={request} /><AnonymizeReservationButton reservationId={row.id} status={row.status} anonymized={row.anonymized} request={request} onChanged={onChanged} onError={onError} /></div></details>;
}
