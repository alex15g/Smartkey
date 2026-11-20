"use client";

import { useEffect, useMemo, useRef, useState, type FormEvent } from "react";
import { createReservation, getQuote } from "@/lib/api/client";
import type { PriceQuote, PublicCabin, PublicExtra, PublicProperty } from "@/lib/api/types";
import { localDateTimeToIso, money, validSearchDates } from "@/lib/booking";
import { addCalendarDays } from "@/lib/calendar-dates";
import { hasMessage } from "@/lib/i18n";
import { useLocale, useT } from "@/lib/i18n/context";
import { checkOutNotAfterCheckIn, type StayRange } from "@/lib/stay-range";
import { hourOptions } from "@/lib/time-options";
import { clearReservationIdempotencyKey, getReservationIdempotencyKey } from "@/lib/reservationIdempotency";

export function ReservationForm({ property, cabin, extras = [], initialCheckIn = "", initialCheckOut = "", initialGuests = 2, dates, onDatesChange, onQuote }: {
  property: PublicProperty; cabin: PublicCabin; extras?: PublicExtra[]; initialCheckIn?: string; initialCheckOut?: string; initialGuests?: number;
  dates?: StayRange; onDatesChange?: (range: StayRange) => void; onQuote?: (quote: PriceQuote | null) => void;
}) {
  const t = useT();
  const locale = useLocale();
  const instant = cabin.instantBooking === true;
  //dates are owned by the parent when it passes them, otherwise by this form
  const [ownDates, setOwnDates] = useState<StayRange>({ checkIn: initialCheckIn, checkOut: initialCheckOut });
  const { checkIn, checkOut } = dates ?? ownDates;
  const changeDates = onDatesChange ?? setOwnDates;
  const [guests, setGuests] = useState(String(initialGuests));
  const [selectedExtras, setSelectedExtras] = useState<string[]>([]);
  const [coupon, setCoupon] = useState("");
  const [name, setName] = useState("");
  const [email, setEmail] = useState("");
  const [arrivalTime, setArrivalTime] = useState("");
  const [notes, setNotes] = useState("");
  const [paymentMethod, setPaymentMethod] = useState(property.paymentMethods[0]?.method ?? "CASH");
  const [acceptedTerms, setAcceptedTerms] = useState(false);
  const [acceptedPolicy, setAcceptedPolicy] = useState(false);
  const [acceptedPrivacy, setAcceptedPrivacy] = useState(false);
  const [quoted, setQuoted] = useState<{ key: string; quote: PriceQuote } | null>(null);
  const [quoteError, setQuoteError] = useState("");
  const [error, setError] = useState("");
  const [result, setResult] = useState("");
  const [guestUrl, setGuestUrl] = useState("");
  const [loadingQuote, setLoadingQuote] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const donePanel = useRef<HTMLDivElement>(null);

  //the api status code is shown with the same words as on the guest page
  function guestStatusText(status: string) {
    const key = `guest.status.${status}`;
    return hasMessage(key) ? t(key) : status;
  }

  const reversedDates = checkOutNotAfterCheckIn(checkIn, checkOut);
  const tooManyGuests = Number(guests) > cabin.capacity;
  const datesValid = useMemo(() => validSearchDates(checkIn, checkOut, Number(guests)), [checkIn, checkOut, guests]);
  //a quote is shown only while the dates and guests are the ones it was calculated for
  const quoteKey = `${checkIn}|${checkOut}|${guests}|${[...selectedExtras].sort().join(",")}|${coupon.trim()}`;
  const quote = quoted?.key === quoteKey ? quoted.quote : null;

  //the booking column shows the same figure in its summary
  useEffect(() => { onQuote?.(quote); }, [quote, onQuote]);
  //the answer takes over from the form, so the reader is moved to it
  useEffect(() => { if (result) donePanel.current?.focus(); }, [result]);

  async function loadQuote() {
    if (!datesValid) {
      setQuoteError(t("form.quoteInvalid"));
      return;
    }
    setLoadingQuote(true);
    setQuoteError("");
    setQuoted(null);
    try {
      const from = localDateTimeToIso(checkIn, property.checkInTime, property.timezone);
      const to = localDateTimeToIso(checkOut, property.checkOutTime, property.timezone);
      const options = { extraIds: selectedExtras, coupon: coupon.trim() };
      setQuoted({ key: quoteKey, quote: await getQuote(cabin.id, from, to, Number(guests), options) });
    } catch (caught) {
      //the api gives one answer for every coupon that cannot be used
      const refused = coupon.trim() !== "" && caught instanceof Error && caught.message.includes("coupon");
      setQuoteError(refused ? t("form.couponInvalid") : t("form.quoteFailed"));
    } finally {
      setLoadingQuote(false);
    }
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError("");
    setResult("");
    setGuestUrl("");
    if (!acceptedTerms || !acceptedPolicy || !acceptedPrivacy) {
      setError(t("form.mustAccept"));
      return;
    }
    if (!datesValid || Number(guests) > cabin.capacity) {
      setError(t("form.invalidGuests", { max: cabin.capacity }));
      return;
    }
    setSubmitting(true);
    try {
      const payload = {
        propertySlug: property.slug,
        cabinId: cabin.id,
        guestName: name.trim(),
        guestEmail: email.trim().toLowerCase(),
        guestCount: Number(guests),
        checkIn: localDateTimeToIso(checkIn, property.checkInTime, property.timezone),
        checkOut: localDateTimeToIso(checkOut, property.checkOutTime, property.timezone),
        estimatedArrivalTime: arrivalTime || null,
        guestNotes: notes.trim() || null,
        paymentMethod,
        extraIds: selectedExtras,
        couponCode: coupon.trim() || null,
        termsVersion: property.termsVersion,
        cancellationPolicyVersion: property.cancellationPolicyVersion,
        termsAccepted: true,
        cancellationPolicyAccepted: true,
        privacyAccepted: true,
      };
      const idempotencyKey = await getReservationIdempotencyKey(cabin.id, payload);
      const response = await createReservation(payload, idempotencyKey);
      clearReservationIdempotencyKey(cabin.id, idempotencyKey);
      setResult(response.status === "CONFIRMED" ? t("form.sentInstant") : t("form.sent", { status: guestStatusText(response.status) }));
      //the link is also sent by email, only http links are shown
      if (response.guestReservationUrl && /^https?:\/\//.test(response.guestReservationUrl)) setGuestUrl(response.guestReservationUrl);
    } catch (caught) {
      setError(caught instanceof Error ? caught.message : t("form.failed"));
    } finally {
      setSubmitting(false);
    }
  }

  const instructions = property.paymentMethods.find((item) => item.method === paymentMethod)?.instructions;

  return <section id="rezervare" className="card p-6 md:p-8">
    <h2 className="font-display text-2xl font-semibold text-emerald-950">{t("form.title")}</h2>
    {instant && <p className="notice mt-3 text-sm font-semibold">{t("form.instantBadge")}</p>}

    {result
      ? <div ref={donePanel} tabIndex={-1} role="status" className="notice mt-6 grid gap-3 text-sm leading-6">
        <p className="font-bold">{result}</p>
        <p>{t("form.doneHint")}</p>
        {guestUrl && <><p>{t("form.trackText")}</p><a className="button justify-self-start" href={guestUrl}>{t("form.trackLink")}</a></>}
      </div>
      : <form onSubmit={submit} className="mt-6 grid gap-7">
        <fieldset className="form-step">
          <legend className="form-step-title">{t("form.step.stay")}</legend>
          <div className="form-step-body">
          <div className="grid gap-4 sm:grid-cols-2">
            <div className="field"><label htmlFor="check-in">{t("search.checkIn")}</label><input id="check-in" type="date" value={checkIn} onChange={(event) => changeDates({ checkIn: event.target.value, checkOut })} required /></div>
            <div className="field"><label htmlFor="check-out">{t("search.checkOut")}</label>
              <input id="check-out" type="date" value={checkOut} min={checkIn ? addCalendarDays(checkIn, 1) : undefined}
                aria-invalid={reversedDates || undefined} aria-describedby={reversedDates ? "check-out-error" : undefined}
                onChange={(event) => changeDates({ checkIn, checkOut: event.target.value })} required />
              {reversedDates && <p className="error text-sm" id="check-out-error" role="alert">{t("search.checkOutAfter")}</p>}</div>
            <div className="field"><label htmlFor="guest-count">{t("form.guests")}</label><input id="guest-count" type="number" min="1" max={cabin.capacity} value={guests}
              aria-invalid={tooManyGuests || undefined} aria-describedby={tooManyGuests ? "guest-count-error" : undefined}
              onChange={(event) => setGuests(event.target.value)} required />
              {tooManyGuests && <p className="error text-sm" id="guest-count-error" role="alert">{t("form.guestsTooMany", { max: cabin.capacity })}</p>}</div>
            <div className="field"><label htmlFor="arrival-time">{t("form.arrival")}</label>
              <select id="arrival-time" value={arrivalTime} onChange={(event) => setArrivalTime(event.target.value)}>
                <option value="">—</option>
                {hourOptions(arrivalTime).map((hour) => <option key={hour} value={hour}>{hour}</option>)}
              </select></div>
          </div>
          {extras.length > 0 && <fieldset className="grid gap-2">
            <legend className="font-bold">{t("form.extras")}</legend>
            {extras.map((extra) => <label key={extra.id} className="flex items-start gap-3 text-sm">
              <input type="checkbox" checked={selectedExtras.includes(extra.id)} onChange={(event) => setSelectedExtras((current) => event.target.checked ? [...current, extra.id] : current.filter((id) => id !== extra.id))} />
              <span>{extra.name} · {money(extra.price, extra.currency, locale)} {extra.mode === "PER_NIGHT" ? t("form.extraPerNight") : t("form.extraPerStay")}{extra.description ? <span className="block text-stone-600">{extra.description}</span> : null}</span>
            </label>)}
          </fieldset>}
          <div className="field"><label htmlFor="coupon-code">{t("form.coupon")}</label><input id="coupon-code" maxLength={40} autoComplete="off" value={coupon} onChange={(event) => setCoupon(event.target.value)} /></div>
          <button className="button button-accent w-full sm:w-auto sm:justify-self-start" type="button" onClick={loadQuote} disabled={loadingQuote || !datesValid}>
            {loadingQuote ? t("form.quoting") : t("form.quote")}
          </button>
          {quoteError && <p className="error" role="alert">{quoteError}</p>}
          {quote && <div className="notice" aria-label={t("form.quoteLabel")}>
            <h4 className="font-bold">{t("form.estimate", { nights: quote.nights })}</h4>
            <dl className="mt-3 grid gap-2 text-sm">
              <div className="flex justify-between"><dt>{t("form.accommodation")}</dt><dd>{money(quote.accommodation, quote.currency, locale)}</dd></div>
              {quote.longStayDiscount !== 0 && <div className="flex justify-between"><dt>{t("form.discount")}</dt><dd>−{money(quote.longStayDiscount, quote.currency, locale)}</dd></div>}
              {!!quote.lastMinuteDiscount && <div className="flex justify-between"><dt>{t("form.discountLastMinute")}</dt><dd>−{money(quote.lastMinuteDiscount, quote.currency, locale)}</dd></div>}
              {!!quote.gapDiscount && <div className="flex justify-between"><dt>{t("form.discountGap")}</dt><dd>−{money(quote.gapDiscount, quote.currency, locale)}</dd></div>}
              {!!quote.couponDiscount && <div className="flex justify-between"><dt>{t("form.couponLine", { code: quote.couponCode ?? "" })}</dt><dd>−{money(quote.couponDiscount, quote.currency, locale)}</dd></div>}
              {quote.extraGuests !== 0 && <div className="flex justify-between"><dt>{t("form.extraGuests")}</dt><dd>{money(quote.extraGuests, quote.currency, locale)}</dd></div>}
              {quote.cleaningFee !== 0 && <div className="flex justify-between"><dt>{t("form.cleaning")}</dt><dd>{money(quote.cleaningFee, quote.currency, locale)}</dd></div>}
              {(quote.extras ?? []).map((line) => <div key={line.id} className="flex justify-between"><dt>{line.units > 1 ? `${line.name} × ${line.units}` : line.name}</dt><dd>{money(line.lineTotal, quote.currency, locale)}</dd></div>)}
              <div className="flex justify-between border-t border-emerald-200 pt-2 text-base font-bold"><dt>{t("form.total")}</dt><dd>{money(quote.total, quote.currency, locale)}</dd></div>
            </dl>
          </div>}
          </div>
        </fieldset>

        <fieldset className="form-step">
          <legend className="form-step-title">{t("form.step.you")}</legend>
          <div className="form-step-body">
          <div className="grid gap-4 sm:grid-cols-2">
            <div className="field"><label htmlFor="guest-name">{t("form.name")}</label><input id="guest-name" autoComplete="name" maxLength={160} value={name} onChange={(event) => setName(event.target.value)} required /></div>
            <div className="field"><label htmlFor="guest-email">{t("form.email")}</label><input id="guest-email" type="email" autoComplete="email" maxLength={254} value={email} onChange={(event) => setEmail(event.target.value)} required /></div>
          </div>
          <div className="field"><label htmlFor="guest-notes">{t("form.notes")}</label><textarea id="guest-notes" rows={3} maxLength={2000} value={notes} onChange={(event) => setNotes(event.target.value)} /></div>
          <div className="field"><label htmlFor="payment-method">{t("form.payment")}</label><select id="payment-method" value={paymentMethod} onChange={(event) => setPaymentMethod(event.target.value as typeof paymentMethod)} required>
            {property.paymentMethods.map((method) => <option key={method.method} value={method.method}>{t(`pay.${method.method}`)}</option>)}
          </select></div>
          {instructions && <p className="text-sm text-stone-600">{t("form.paymentInstructions", { text: instructions })}</p>}
          </div>
        </fieldset>

        <fieldset className="form-step">
          <legend className="form-step-title">{t("form.step.confirm")}</legend>
          <div className="form-step-body">
          <details className="notice text-sm leading-6"><summary className="cursor-pointer font-bold">{t("form.terms", { version: property.termsVersion })}</summary><p className="mt-2 whitespace-pre-wrap">{property.termsText}</p></details>
          <label className="flex items-start gap-3 text-sm"><input type="checkbox" checked={acceptedTerms} onChange={(event) => setAcceptedTerms(event.target.checked)} required /><span>{t("form.acceptTerms")}</span></label>
          <details className="notice text-sm leading-6"><summary className="cursor-pointer font-bold">{t("form.policy", { version: property.cancellationPolicyVersion })}</summary><p className="mt-2 whitespace-pre-wrap">{property.cancellationPolicy}</p></details>
          <label className="flex items-start gap-3 text-sm"><input type="checkbox" checked={acceptedPolicy} onChange={(event) => setAcceptedPolicy(event.target.checked)} required /><span>{t("form.acceptPolicy")}</span></label>
          <details className="notice text-sm leading-6"><summary className="cursor-pointer font-bold">{t("form.privacyTitle")}</summary><p className="mt-2">{t("form.privacyBody")}</p></details>
          <label className="flex items-start gap-3 text-sm"><input type="checkbox" checked={acceptedPrivacy} onChange={(event) => setAcceptedPrivacy(event.target.checked)} required /><span>{t("form.acceptPrivacyPre")}<a className="underline" href="/confidentialitate" target="_blank" rel="noreferrer">{t("form.privacyLink")}</a>{t("form.acceptPrivacyPost")}</span></label>
          {error && <p className="error" role="alert">{error}</p>}
          <p className="text-xs leading-5 text-stone-600">{instant ? t("form.offlineNoteInstant") : t("form.offlineNote")}</p>
          <button className="button w-full sm:w-auto sm:justify-self-start" type="submit" disabled={submitting}>{submitting ? t("form.submitting") : instant ? t("form.submitInstant") : t("form.submit")}</button>
          </div>
        </fieldset>
      </form>}
  </section>;
}
