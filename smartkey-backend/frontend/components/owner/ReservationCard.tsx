"use client";

import { useState } from "react";
import { amountText } from "../../lib/booking";
import { hasMessage, intlLocale } from "../../lib/i18n";
import { useLocale, useT } from "../../lib/i18n/context";
import { reservationDisplayStatus } from "../../lib/status";
import { StatusBadge } from "../ui/StatusBadge";
import { AccessCodePanel } from "./AccessCodePanel";
import { AnonymizeReservationButton } from "./AnonymizeReservationButton";
import { ReservationDeviceState } from "./DeviceStateBadges";
import { ExtendStayPanel } from "./ExtendStayPanel";
import { OnlineCheckInInfo } from "./OnlineCheckInInfo";
import { PaymentPanel, toLocalInput } from "./PaymentPanel";
import { ReservationHistoryPanel } from "./ReservationHistoryPanel";
import { ReservationPricePanel } from "./ReservationPricePanel";
import { StayTimeRequest, StayTimeRequestsPanel } from "./StayTimeRequestsPanel";
import { messageLogRows } from "./message-log";
import { DateHourField, Field, Rows } from "./OwnerFormParts";
import type { Box, Reservation, Row } from "./owner-shared";

const DAY_MS = 24 * 60 * 60 * 1000;

type Props = {
  row: Reservation; boxes: Box[]; messages: Row[]; stayRequests: StayTimeRequest[];
  request: <T,>(path: string, init?: RequestInit) => Promise<T>;
  onChanged: () => Promise<void>; onError: (message: string) => void;
};

export function ReservationCard({ row, boxes, messages, stayRequests, request, onChanged, onError }: Props) {
  const t = useT();
  const locale = useLocale();
  const [rejectReason, setRejectReason] = useState("");
  const [cancelReason, setCancelReason] = useState("");
  const [note, setNote] = useState(row.ownerNote ?? "");
  const [editing, setEditing] = useState(false);
  const [guestName, setGuestName] = useState(row.guestName);
  const [guestEmail, setGuestEmail] = useState(row.guestEmail);
  const [guestCount, setGuestCount] = useState(String(row.guestCount));
  //the inputs show local time and are read back as local time, so a save does not shift the stay
  const [checkIn, setCheckIn] = useState(toLocalInput(row.checkIn));
  const [checkOut, setCheckOut] = useState(toLocalInput(row.checkOut));
  const [deviceEvents, setDeviceEvents] = useState<Row[]>([]);

  const reservationBox = boxes.find((box) => box.slots.some((slot) => slot.cabinId === row.cabinId));
  const reservationSlot = reservationBox?.slots.find((slot) => slot.cabinId === row.cabinId);
  const reservationMessages = messageLogRows(messages.filter((message) => message.reservationId === row.id), locale);
  const displayStatus = reservationDisplayStatus(row.status, row.checkIn);
  const nights = Math.max(1, Math.round((Date.parse(row.checkOut) - Date.parse(row.checkIn)) / DAY_MS));
  const sourceKey = `owner.rs.src.${row.source}`;
  const sourceText = row.source ? (hasMessage(sourceKey) ? t(sourceKey) : String(row.source)) : "—";
  const canEdit = ["PENDING", "CONFIRMED"].includes(row.status);
  const canCancel = ["CONFIRMED", "CHECKED_IN", "OVERDUE", "PENDING"].includes(row.status);
  const hasCodes = ["CONFIRMED", "CHECKED_IN", "OVERDUE"].includes(row.status);
  const stayDates = `${new Date(row.checkIn).toLocaleDateString(intlLocale(locale))} – ${new Date(row.checkOut).toLocaleDateString(intlLocale(locale))}`;

  async function post(path: string, body?: unknown) {
    try {
      await request(path, { method: path.endsWith("/note") ? "PUT" : "POST", body: body === undefined ? undefined : JSON.stringify(body) });
      await onChanged();
    } catch (e) { onError(e instanceof Error ? e.message : t("owner.failed")); }
  }

  //both actions cannot be undone, so the owner confirms first
  async function decide(action: "reject" | "cancel") {
    const reason = action === "reject" ? rejectReason : cancelReason;
    if (!window.confirm(t(action === "reject" ? "owner.rc.confirmReject" : "owner.rc.confirmCancel", { name: row.guestName }))) return;
    await post(`reservations/${row.id}/${action}`, { reason });
  }

  async function saveStay(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    try {
      await request(`reservations/${row.id}`, {
        method: "PUT",
        body: JSON.stringify({
          guestName, guestEmail, guestCount: Number(guestCount),
          checkIn: new Date(checkIn).toISOString(), checkOut: new Date(checkOut).toISOString(),
        }),
      });
      setEditing(false);
      await onChanged();
    } catch (e) { onError(e instanceof Error ? e.message : t("owner.rc.updateFailed")); }
  }

  async function loadReservationEvents() {
    if (!reservationBox) return;
    try {
      const rows = await request<Row[]>(`key-boxes/${reservationBox.id}/events?limit=100`);
      const slotNumber = reservationBox.slots.find((slot) => slot.cabinId === row.cabinId)?.slotNumber;
      setDeviceEvents(rows.filter((event) => Number(event.slotNumber) === slotNumber));
    } catch (error) { onError(error instanceof Error ? error.message : t("owner.rc.eventsFailed")); }
  }

  return <details className="rounded-xl border border-stone-200 p-4">
    <summary className="cursor-pointer">
      <span className="font-bold">{row.guestName}</span>
      <span className="ml-2 text-sm text-stone-500">{row.cabinName} · {stayDates}</span>
      <span className="ml-2"><StatusBadge kind="reservation" status={displayStatus} /></span>
    </summary>

    <div className="mt-4 grid grid-cols-1 gap-5 text-sm">
      <dl className="grid gap-x-6 gap-y-3 border-b border-stone-200 pb-4 sm:grid-cols-2 lg:grid-cols-4">
        <div><dt className="text-stone-500">{t("owner.rc.stayAndGuests")}</dt>
          <dd className="mt-1 font-semibold">{stayDates}</dd>
          <dd className="text-stone-600">{t("owner.rc.nights", { count: nights })} · {t("owner.rc.emailLine", { email: row.guestEmail, count: row.guestCount })}</dd></div>
        <div><dt className="text-stone-500">{t("owner.rc.source")}</dt><dd className="mt-1 font-semibold">{sourceText}</dd></div>
        <div><dt className="text-stone-500">{t("owner.rc.total")}</dt>
          <dd className="mt-1 font-semibold">{row.totalPrice == null ? t("owner.rc.noPrice") : amountText(row.totalPrice, row.currency, locale)}</dd></div>
        <div><dt className="text-stone-500">{t("owner.rc.payment")}</dt><dd className="mt-1"><StatusBadge kind="payment" status={row.paymentStatus} /></dd></div>
      </dl>

      {(row.status === "PENDING" || canCancel) && <section className="grid grid-cols-1 gap-3">
        <h3 className="font-bold">{t("owner.rc.decide")}</h3>
        {row.status === "PENDING" && <>
          <button className="button justify-self-start" onClick={() => void post(`reservations/${row.id}/confirm`)}>{t("owner.rc.confirm")}</button>
          <div className="flex flex-wrap items-start gap-2">
            <div className="field min-w-[12rem] flex-1"><input aria-label={t("owner.rc.rejectAria")} value={rejectReason} onChange={(e) => setRejectReason(e.target.value)} placeholder={t("owner.rc.rejectPh")} /></div>
            <button className="button button-danger" disabled={!rejectReason.trim()} onClick={() => void decide("reject")}>{t("owner.rc.reject")}</button>
          </div>
        </>}
        {canCancel && <div className="flex flex-wrap items-start gap-2">
          <div className="field min-w-[12rem] flex-1"><input aria-label={t("owner.rc.cancelAria")} value={cancelReason} onChange={(e) => setCancelReason(e.target.value)} placeholder={t("owner.rc.cancelPh")} /></div>
          <button className="button button-danger" disabled={!cancelReason.trim()} onClick={() => void decide("cancel")}>{t("owner.rc.cancel")}</button>
        </div>}
      </section>}

      {row.status === "CHECKED_IN" && <ExtendStayPanel reservationId={row.id} request={request} onChanged={onChanged} />}

      <section className="grid grid-cols-1 gap-3 border-t border-stone-200 pt-4">
        {canEdit && <>
          <button className="link-action justify-self-start" onClick={() => setEditing(!editing)}>{editing ? t("owner.rc.closeEdit") : t("owner.rc.edit")}</button>
          {editing && <form className="grid gap-3 sm:grid-cols-2" onSubmit={saveStay}>
            <Field name={`guest-${row.id}`} label={t("owner.cf.name")} value={guestName} onChange={setGuestName} />
            <Field name={`email-${row.id}`} label={t("owner.tc.email")} type="email" value={guestEmail} onChange={setGuestEmail} />
            <Field name={`count-${row.id}`} label={t("owner.rc.guests")} type="number" min="1" value={guestCount} onChange={setGuestCount} />
            <DateHourField id={`in-${row.id}`} label="Check-in" initial={checkIn} defaultHour="15:00" onChange={setCheckIn} />
            <DateHourField id={`out-${row.id}`} label="Check-out" initial={checkOut} defaultHour="11:00" onChange={setCheckOut} />
            <button className="button sm:col-span-2">{t("owner.rc.saveChanges")}</button>
          </form>}
        </>}
        <label className="field"><span>{t("owner.c.note")}</span><textarea value={note} onChange={(e) => setNote(e.target.value)} maxLength={2000} /></label>
        <button className="button button-secondary justify-self-start" onClick={() => void post(`reservations/${row.id}/note`, { note })}>{t("owner.rc.saveNote")}</button>
      </section>

      {/*the money and history parts are secondary, they start closed so the card stays short on a phone*/}
      <details className="fold border-t border-stone-200 pt-2">
        <summary><h3 className="font-bold">{t("owner.rc.money")}</h3></summary>
        <div className="mt-2 grid grid-cols-1 gap-3">
          <ReservationPricePanel reservation={row} request={request} onChanged={onChanged} />
          <PaymentPanel reservation={row} request={request} onChanged={onChanged} />
        </div>
      </details>

      {(hasCodes || reservationBox || stayRequests.length > 0) && <section className="grid grid-cols-1 gap-3 border-t border-stone-200 pt-4">
        <h3 className="font-bold">{t("owner.rc.access")}</h3>
        {hasCodes && <AccessCodePanel reservationId={row.id} status={row.status} request={request} />}
        {reservationBox && <ReservationDeviceState online={reservationBox.online} firmwareVersion={reservationBox.firmwareVersion}
          keyState={reservationSlot?.keyState} doorState={reservationSlot?.doorState} />}
        {stayRequests.length > 0 && <div>
          <h4 className="font-bold">{t("owner.rc.stayRequests")}</h4>
          <StayTimeRequestsPanel requests={stayRequests} request={request} onChanged={onChanged} onError={onError} />
        </div>}
      </section>}

      <details className="fold border-t border-stone-200 pt-2">
        <summary><h3 className="font-bold">{t("owner.rc.history")}</h3></summary>
        <div className="mt-2 grid grid-cols-1 gap-3">
          <div><h4 className="font-bold">{t("owner.rc.messageLog")}</h4>
            <Rows rows={reservationMessages} empty={t("owner.rc.noMessages")} stack
              fields={["type", "status", "scheduledAt", "sentAt", "attempts", "lastError"]} badges={{ status: "message" }} /></div>
          {reservationBox && <div><h4 className="font-bold">{t("owner.rc.keyHistory")}</h4>
            <button className="link-action" onClick={() => void loadReservationEvents()}>{t("owner.rc.loadEvents")}</button>
            <Rows rows={deviceEvents} empty={t("owner.rc.noEvents")} fields={["type", "occurredAt", "slotNumber", "detail"]} /></div>}
          <ReservationHistoryPanel reservationId={row.id} request={request} />
          <OnlineCheckInInfo reservationId={row.id} status={row.status} anonymized={row.anonymized} request={request} />
        </div>
      </details>

      <section className="border-t border-stone-200 pt-4">
        <h3 className="font-bold">{t("owner.rc.privacy")}</h3>
        <AnonymizeReservationButton reservationId={row.id} status={row.status} anonymized={row.anonymized} request={request} onChanged={onChanged} onError={onError} />
      </section>
    </div>
  </details>;
}
