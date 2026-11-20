"use client";

import { PaymentPanel } from "./PaymentPanel";
import { Rows } from "./OwnerFormParts";
import type { OwnerContext, Reservation } from "./owner-shared";

export function PaymentsSection({ ctx, reservations }: { ctx: OwnerContext; reservations: Reservation[] }) {
  const { request, refreshReservations } = ctx;
  return <section className="mt-6 grid gap-5"><article className="card p-5"><h2 className="text-xl font-bold">Încasări înregistrate</h2><p className="text-sm text-stone-500">Înregistrare manuală pentru plăți offline. SmartKey nu procesează plăți online.</p><Rows rows={reservations} empty="Alege un interval care include rezervări." fields={["guestName", "cabinName", "totalPrice", "currency", "paymentStatus", "status"]} badges={{ paymentStatus: "payment", status: "reservation" }} /></article><div className="grid gap-4">{reservations.filter((r) => r.status !== "REJECTED").map((reservation) => <PaymentPanel key={reservation.id} reservation={reservation} request={request} onChanged={refreshReservations} />)}</div></section>;
}
