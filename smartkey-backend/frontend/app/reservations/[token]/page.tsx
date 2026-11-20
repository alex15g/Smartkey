import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { GuestCheckInForm } from "@/components/public/GuestCheckInForm";
import { GuestHouseGuide } from "@/components/public/GuestHouseGuide";
import { StatusBadge } from "@/components/ui/StatusBadge";
import { GuestReservationActions } from "@/components/public/GuestReservationActions";
import { GuestStayTimeRequests } from "@/components/public/GuestStayTimeRequests";
import { serverGet } from "@/lib/api/client";
import { formatStayDate } from "@/lib/booking";
import type { GuestReservation } from "@/lib/api/types";
import { hasMessage } from "@/lib/i18n";
import { getTranslator } from "@/lib/i18n/server";
import { paymentStatusLabel } from "@/lib/payment-status";

export const dynamic = "force-dynamic";

export async function generateMetadata(): Promise<Metadata> {
  const { t } = await getTranslator();
  return { title: t("meta.guest.title"), robots: { index: false, follow: false } };
}

export default async function GuestReservationPage({ params }: { params: Promise<{ token: string }> }) {
  const { token } = await params;
  const { locale, t } = await getTranslator();
  let reservation: GuestReservation;
  try {
    reservation = await serverGet<GuestReservation>(`/public/reservations/${encodeURIComponent(token)}`);
  } catch {
    notFound();
  }
  const statusKey = `guest.status.${reservation.status}`;
  //a payment method the dictionary does not know is shown as the api sends it
  const methodKey = `pay.${reservation.paymentMethod}`;
  const paymentMethodText = !reservation.paymentMethod ? t("guest.unselected") : hasMessage(methodKey) ? t(methodKey) : reservation.paymentMethod;
  return <main className="container max-w-3xl py-10 md:py-16">
    <h1 className="font-display text-3xl font-semibold text-emerald-950">{t("guest.welcome", { name: reservation.guestName })}</h1>
    <section className="card mt-7 p-6 md:p-8"><div className="flex flex-wrap items-start justify-between gap-4"><div><h2 className="font-display text-2xl font-semibold">{reservation.cabinName}</h2><p className="mt-1 text-stone-600">{reservation.propertyName} · {reservation.location}</p></div><StatusBadge kind="reservation" status={reservation.status} label={hasMessage(statusKey) ? t(statusKey) : undefined} /></div>
      <dl className="mt-7 grid gap-5 sm:grid-cols-2">
        <div><dt className="text-sm text-stone-500">{t("guest.arrival")}</dt><dd className="mt-1 font-bold">{formatStayDate(reservation.checkIn, reservation.timezone, locale)}</dd><dd className="text-sm text-stone-600">{t("guest.from", { time: reservation.standardCheckInTime })}</dd></div>
        <div><dt className="text-sm text-stone-500">{t("guest.departure")}</dt><dd className="mt-1 font-bold">{formatStayDate(reservation.checkOut, reservation.timezone, locale)}</dd></div>
        <div><dt className="text-sm text-stone-500">{t("guest.guests")}</dt><dd className="mt-1 font-bold">{reservation.guestCount}</dd></div>
        <div><dt className="text-sm text-stone-500">{t("guest.payment")}</dt><dd className="mt-1 font-bold">{paymentMethodText}</dd><dd className="mt-2"><StatusBadge kind="payment" status={reservation.paymentStatus} label={paymentStatusLabel(reservation.paymentStatus, locale)} /></dd></div>
      </dl>
      {reservation.paymentInstructions && <div className="notice mt-6"><h3 className="font-bold">{t("guest.payInstructions")}</h3><p className="mt-2 whitespace-pre-wrap text-sm leading-6">{reservation.paymentInstructions}</p><p className="mt-2 text-xs text-stone-600">{t("guest.payNote")}</p></div>}
      {reservation.arrivalInstructions && reservation.status === "CONFIRMED" && <div className="mt-6"><h3 className="font-bold">{t("guest.arrivalInstructions")}</h3><p className="mt-2 whitespace-pre-wrap text-sm leading-6 text-stone-600">{reservation.arrivalInstructions}</p><p className="mt-2 text-xs text-stone-500">{t("guest.codesNote")}</p></div>}
      <GuestCheckInForm token={token} allowed={reservation.checkInAllowed} houseRules={reservation.houseRules} checkIn={reservation.onlineCheckIn} />
      <GuestHouseGuide sections={reservation.houseGuide ?? []} />
      {reservation.cancellationPolicy && <div className="mt-6 border-t border-stone-200 pt-5"><h3 className="font-bold">{t("guest.cancelPolicy")} {reservation.cancellationPolicyVersion ? `· ${reservation.cancellationPolicyVersion}` : ""}</h3><p className="mt-2 whitespace-pre-wrap text-sm leading-6 text-stone-600">{reservation.cancellationPolicy}</p></div>}
      <GuestStayTimeRequests token={token} timezone={reservation.timezone} earlyAllowed={reservation.earlyCheckInRequestAllowed}
        lateAllowed={reservation.lateCheckOutRequestAllowed} requests={reservation.stayTimeRequests ?? []} />
      <GuestReservationActions token={token} allowed={reservation.cancellationAllowed} />
    </section>
    <p className="mt-5 text-center text-xs text-stone-500">{t("guest.footer")}</p>
  </main>;
}
