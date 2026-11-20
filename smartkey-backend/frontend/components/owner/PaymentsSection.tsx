"use client";

import { useT } from "../../lib/i18n/context";
import { PaymentPanel } from "./PaymentPanel";
import { Rows } from "./OwnerFormParts";
import type { OwnerContext, Reservation } from "./owner-shared";

export function PaymentsSection({ ctx, reservations }: { ctx: OwnerContext; reservations: Reservation[] }) {
  const { request, refreshReservations } = ctx;
  const t = useT();
  return <section className="mt-6 grid gap-5"><article className="card p-5"><h2 className="text-xl font-bold">{t("owner.ps.title")}</h2><p className="text-sm text-stone-500">{t("owner.ps.hint")}</p><Rows rows={reservations} empty={t("owner.ps.empty")} fields={["guestName", "cabinName", "totalPrice", "currency", "paymentStatus", "status"]} badges={{ paymentStatus: "payment", status: "reservation" }} /></article><div className="grid gap-4">{reservations.filter((r) => r.status !== "REJECTED").map((reservation) => <PaymentPanel key={reservation.id} reservation={reservation} request={request} onChanged={refreshReservations} />)}</div></section>;
}
