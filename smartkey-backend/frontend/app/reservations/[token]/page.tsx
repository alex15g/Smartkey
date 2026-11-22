import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { GuestCheckInForm } from "@/components/public/GuestCheckInForm";
import { GuestHouseGuide } from "@/components/public/GuestHouseGuide";
import { StatusBadge } from "@/components/ui/StatusBadge";
import { GuestReservationActions } from "@/components/public/GuestReservationActions";
import { GuestStayTimeRequests } from "@/components/public/GuestStayTimeRequests";
import { serverGet } from "@/lib/api/client";
import { formatStayDate, money } from "@/lib/booking";
import type { GuestReservation } from "@/lib/api/types";
import { hasMessage, type MessageKey } from "@/lib/i18n";
import { getTranslator } from "@/lib/i18n/server";
import { shortTime } from "@/lib/time-options";
import { paymentStatusLabel } from "@/lib/payment-status";

//the backend default text, shown translated so that a guest reading Romanian does not get English
const DEFAULT_ARRIVAL_INSTRUCTIONS = "Use the Arrival PIN to collect the key from the key box.";

export const dynamic = "force-dynamic";

export async function generateMetadata(): Promise<Metadata> {
  const { t } = await getTranslator();
  return { title: t("meta.guest.title"), robots: { index: false, follow: false } };
}

//the steps answer "what do I do now", derived from the status the api reports
function nextSteps(reservation: GuestReservation): MessageKey[] {
  if (reservation.status === "PENDING") return ["guest.next.confirm"];
  if (reservation.status === "CONFIRMED") {
    const steps: MessageKey[] = [];
    if (reservation.checkInAllowed || reservation.onlineCheckIn) steps.push("guest.next.checkIn");
    return [...steps, "guest.next.codes", "guest.next.arrive"];
  }
  if (["CHECKED_IN", "OVERDUE"].includes(reservation.status)) return ["guest.next.stay"];
  if (reservation.status === "CHECKED_OUT") return ["guest.next.done"];
  return ["guest.next.closed"];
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
  const houseGuide = reservation.houseGuide ?? [];
  const stayRequests = reservation.stayTimeRequests ?? [];
  const showCheckIn = reservation.checkInAllowed || Boolean(reservation.onlineCheckIn);
  const showStayRequests = reservation.earlyCheckInRequestAllowed || reservation.lateCheckOutRequestAllowed || stayRequests.length > 0;
  const showArrival = Boolean(reservation.arrivalInstructions) && reservation.status === "CONFIRMED";
  const showCancel = reservation.cancellationAllowed || Boolean(reservation.cancellationPolicy);
  //amounts only exist after the price is set, older api answers do not have the fields at all
  const currency = reservation.priceCurrency ?? "";
  const showAmounts = typeof reservation.totalPrice === "number" && currency !== "";

  return <main className="container max-w-3xl py-10 md:py-16">
    <h1 className="font-display text-3xl font-semibold text-emerald-950">{t("guest.welcome", { name: reservation.guestName })}</h1>

    <section className="card mt-7 p-6 md:p-8">
      <div className="flex flex-wrap items-start justify-between gap-4">
        <div><h2 className="font-display text-2xl font-semibold">{reservation.cabinName}</h2>
          <p className="mt-1 text-stone-600">{reservation.propertyName} · {reservation.location}</p></div>
        <StatusBadge kind="reservation" status={reservation.status} label={hasMessage(statusKey) ? t(statusKey) : undefined} />
      </div>
      <dl className="mt-7 grid gap-5 sm:grid-cols-2">
        <div><dt className="text-sm text-stone-500">{t("guest.arrival")}</dt><dd className="mt-1 font-bold">{formatStayDate(reservation.checkIn, reservation.timezone, locale)}</dd><dd className="text-sm text-stone-600">{t("guest.from", { time: shortTime(reservation.standardCheckInTime) })}</dd></div>
        <div><dt className="text-sm text-stone-500">{t("guest.departure")}</dt><dd className="mt-1 font-bold">{formatStayDate(reservation.checkOut, reservation.timezone, locale)}</dd></div>
        <div><dt className="text-sm text-stone-500">{t("guest.guests")}</dt><dd className="mt-1 font-bold">{reservation.guestCount}</dd></div>
        <div><dt className="text-sm text-stone-500">{t("guest.payment")}</dt><dd className="mt-1 font-bold">{paymentMethodText}</dd><dd className="mt-2"><StatusBadge kind="payment" status={reservation.paymentStatus} label={paymentStatusLabel(reservation.paymentStatus, locale)} /></dd></div>
      </dl>
    </section>

    <section className="card mt-5 p-6 md:p-8">
      <h2 className="font-display text-xl font-semibold text-emerald-950">{t("guest.next.title")}</h2>
      <ol className="mt-4 grid gap-3 text-sm leading-6">
        {nextSteps(reservation).map((step, index) => <li key={step} className="flex gap-3">
          <span aria-hidden="true" className="next-step-number font-display font-semibold text-emerald-700">{index + 1}.</span>
          <span>{t(step)}</span>
        </li>)}
      </ol>
    </section>

    {showAmounts && <section className="card mt-5 p-6 md:p-8" aria-labelledby="guest-amounts-title">
      <h2 id="guest-amounts-title" className="font-display text-xl font-semibold text-emerald-950">{t("guest.amounts.title")}</h2>
      <dl className="mt-4 grid gap-3 text-sm sm:grid-cols-3">
        <div><dt className="text-stone-500">{t("guest.amounts.total")}</dt><dd className="mt-1 font-bold" data-testid="guest-amount-total">{money(reservation.totalPrice ?? 0, currency, locale)}</dd></div>
        <div><dt className="text-stone-500">{t("guest.amounts.paid")}</dt><dd className="mt-1 font-bold" data-testid="guest-amount-paid">{money(reservation.amountPaid ?? 0, currency, locale)}</dd></div>
        <div><dt className="text-stone-500">{t("guest.amounts.due")}</dt><dd className="mt-1 text-lg font-bold text-emerald-950" data-testid="guest-amount-due">{money(reservation.amountDue ?? 0, currency, locale)}</dd></div>
      </dl>
      {(reservation.amountDue ?? 0) <= 0 && <p className="mt-3 text-sm text-stone-600">{t("guest.amounts.settled")}</p>}
    </section>}

    {reservation.paymentInstructions && <section className="card mt-5 p-6 md:p-8">
      <h2 className="font-display text-xl font-semibold text-emerald-950">{t("guest.payInstructions")}</h2>
      <p className="mt-3 whitespace-pre-wrap text-sm leading-6">{reservation.paymentInstructions}</p>
      <p className="mt-2 text-xs text-stone-600">{t("guest.payNote")}</p>
    </section>}

    {showArrival && <section className="card mt-5 p-6 md:p-8">
      <h2 className="font-display text-xl font-semibold text-emerald-950">{t("guest.arrivalInstructions")}</h2>
      <p className="mt-3 whitespace-pre-wrap text-sm leading-6 text-stone-700">{reservation.arrivalInstructions === DEFAULT_ARRIVAL_INSTRUCTIONS ? t("guest.arrivalDefault") : reservation.arrivalInstructions}</p>
      <p className="mt-2 text-xs text-stone-500">{t("guest.codesNote")}</p>
    </section>}

    {showCheckIn && <section className="guest-section card mt-5 p-6 md:p-8">
      <GuestCheckInForm token={token} allowed={reservation.checkInAllowed} houseRules={reservation.houseRules} checkIn={reservation.onlineCheckIn} />
    </section>}

    {houseGuide.length > 0 && <section className="guest-section card mt-5 p-6 md:p-8">
      <GuestHouseGuide sections={houseGuide} />
    </section>}

    {showStayRequests && <section className="guest-section card mt-5 p-6 md:p-8">
      <GuestStayTimeRequests token={token} timezone={reservation.timezone} earlyAllowed={reservation.earlyCheckInRequestAllowed}
        lateAllowed={reservation.lateCheckOutRequestAllowed} requests={stayRequests} />
    </section>}

    {showCancel && <section className="guest-section card mt-5 p-6 md:p-8">
      <h2 className="font-display text-xl font-semibold text-emerald-950">{t("guest.section.cancel")}</h2>
      {reservation.cancellationPolicy && <>
        <h3 className="mt-3 font-bold">{t("guest.cancelPolicy")} {reservation.cancellationPolicyVersion ? `· ${reservation.cancellationPolicyVersion}` : ""}</h3>
        <p className="mt-2 whitespace-pre-wrap text-sm leading-6 text-stone-600">{reservation.cancellationPolicy}</p>
      </>}
      <GuestReservationActions token={token} allowed={reservation.cancellationAllowed} />
    </section>}

    <p className="mt-6 text-center text-xs text-stone-500">{t("guest.footer")}</p>
  </main>;
}
