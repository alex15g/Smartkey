"use client";

import { amountText } from "../../lib/booking";
import { useLocale, useT } from "../../lib/i18n/context";
import { reservationDisplayStatus } from "../../lib/status";
import { PaymentPanel } from "./PaymentPanel";
import { Rows } from "./OwnerFormParts";
import type { OwnerContext, Reservation, Row } from "./owner-shared";

export function PaymentsSection({ ctx, reservations }: { ctx: OwnerContext; reservations: Reservation[] }) {
  const { request, refreshReservations } = ctx;
  const t = useT();
  const locale = useLocale();
  //the total carries its currency, like the amounts on the public site
  const rows: Row[] = reservations.map((reservation) => ({
    ...reservation,
    totalPrice: amountText(reservation.totalPrice, reservation.currency, locale),
    status: reservationDisplayStatus(reservation.status, reservation.checkIn),
  }));
  return <section className="mt-6 grid gap-5"><article className="card p-5"><h2 className="text-xl font-bold">{t("owner.ps.title")}</h2><p className="text-sm text-stone-500">{t("owner.ps.hint")}</p><Rows rows={rows} empty={t("owner.ps.empty")} fields={["guestName", "cabinName", "totalPrice", "paymentStatus", "status"]} badges={{ paymentStatus: "payment", status: "reservation" }} /></article><div className="grid gap-4">{reservations.filter((r) => r.status !== "REJECTED").map((reservation) => <PaymentPanel key={reservation.id} reservation={reservation} request={request} onChanged={refreshReservations} />)}</div></section>;
}
