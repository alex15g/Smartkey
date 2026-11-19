import { notFound } from "next/navigation";
import { GuestCheckInForm } from "@/components/public/GuestCheckInForm";
import { GuestHouseGuide } from "@/components/public/GuestHouseGuide";
import { GuestReservationActions } from "@/components/public/GuestReservationActions";
import { GuestStayTimeRequests } from "@/components/public/GuestStayTimeRequests";
import { serverGet } from "@/lib/api/client";
import { formatStayDate } from "@/lib/booking";
import type { GuestReservation } from "@/lib/api/types";
import { paymentStatusLabel } from "@/lib/payment-status";

export const dynamic = "force-dynamic";
export const metadata = { robots: { index: false, follow: false } };

export default async function GuestReservationPage({ params }: { params: Promise<{ token: string }> }) {
  const { token } = await params;
  let reservation: GuestReservation;
  try {
    reservation = await serverGet<GuestReservation>(`/public/reservations/${encodeURIComponent(token)}`);
  } catch {
    notFound();
  }
  const paymentLabels: Record<string, string> = { CASH: "Numerar", BANK_TRANSFER: "Transfer bancar", REVOLUT: "Revolut" };
  const statusLabels: Record<string, string> = { PENDING: "În așteptarea confirmării", CONFIRMED: "Confirmată", CHECKED_IN: "În desfășurare", CHECKED_OUT: "Încheiată", OVERDUE: "În desfășurare" };
  return <main className="container max-w-3xl py-10 md:py-16">
    <p className="eyebrow">Detaliile sejurului</p><h1 className="mt-2 text-3xl font-bold text-emerald-950">Bun venit, {reservation.guestName}</h1>
    <section className="card mt-7 p-6 md:p-8"><div className="flex flex-wrap items-start justify-between gap-4"><div><h2 className="text-2xl font-bold">{reservation.cabinName}</h2><p className="mt-1 text-stone-600">{reservation.propertyName} · {reservation.location}</p></div><span className="rounded-full bg-emerald-50 px-4 py-2 text-sm font-bold text-emerald-900">{statusLabels[reservation.status] ?? reservation.status}</span></div>
      <dl className="mt-7 grid gap-5 sm:grid-cols-2">
        <div><dt className="text-sm text-stone-500">Sosire</dt><dd className="mt-1 font-bold">{formatStayDate(reservation.checkIn, reservation.timezone)}</dd><dd className="text-sm text-stone-600">de la {reservation.standardCheckInTime}</dd></div>
        <div><dt className="text-sm text-stone-500">Plecare</dt><dd className="mt-1 font-bold">{formatStayDate(reservation.checkOut, reservation.timezone)}</dd></div>
        <div><dt className="text-sm text-stone-500">Oaspeți</dt><dd className="mt-1 font-bold">{reservation.guestCount}</dd></div>
        <div><dt className="text-sm text-stone-500">Plată</dt><dd className="mt-1 font-bold">{reservation.paymentMethod ? paymentLabels[reservation.paymentMethod] : "Neselectată"}</dd><dd className="text-sm text-stone-600">Status: {paymentStatusLabel(reservation.paymentStatus)}</dd></div>
      </dl>
      {reservation.paymentInstructions && <div className="notice mt-6"><h3 className="font-bold">Instrucțiuni de plată</h3><p className="mt-2 whitespace-pre-wrap text-sm leading-6">{reservation.paymentInstructions}</p><p className="mt-2 text-xs text-stone-600">Plata nu este înregistrată automat prin această pagină.</p></div>}
      {reservation.arrivalInstructions && reservation.status === "CONFIRMED" && <div className="mt-6"><h3 className="font-bold">Instrucțiuni de sosire</h3><p className="mt-2 whitespace-pre-wrap text-sm leading-6 text-stone-600">{reservation.arrivalInstructions}</p><p className="mt-2 text-xs text-stone-500">Codurile de acces se trimit numai prin emailurile SmartKey. Această pagină nu afișează PIN-uri.</p></div>}
      <GuestCheckInForm token={token} allowed={reservation.checkInAllowed} houseRules={reservation.houseRules} checkIn={reservation.onlineCheckIn} />
      <GuestHouseGuide sections={reservation.houseGuide ?? []} />
      {reservation.cancellationPolicy && <div className="mt-6 border-t border-stone-200 pt-5"><h3 className="font-bold">Politica de anulare {reservation.cancellationPolicyVersion ? `· ${reservation.cancellationPolicyVersion}` : ""}</h3><p className="mt-2 whitespace-pre-wrap text-sm leading-6 text-stone-600">{reservation.cancellationPolicy}</p></div>}
      <GuestStayTimeRequests token={token} timezone={reservation.timezone} earlyAllowed={reservation.earlyCheckInRequestAllowed}
        lateAllowed={reservation.lateCheckOutRequestAllowed} requests={reservation.stayTimeRequests ?? []} />
      <GuestReservationActions token={token} allowed={reservation.cancellationAllowed} />
    </section>
    <p className="mt-5 text-center text-xs text-stone-500">Păstrează această adresă privată. SmartKey nu afișează aici codurile de acces.</p>
  </main>;
}
