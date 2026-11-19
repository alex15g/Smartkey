"use client";

import { useMemo, useState, type FormEvent } from "react";
import { createReservation, getQuote } from "@/lib/api/client";
import type { PriceQuote, PublicCabin, PublicProperty } from "@/lib/api/types";
import { localDateTimeToIso, validSearchDates } from "@/lib/booking";
import type { StayRange } from "@/lib/stay-range";
import { clearReservationIdempotencyKey, getReservationIdempotencyKey } from "@/lib/reservationIdempotency";

function money(value: number, currency: string) {
  return new Intl.NumberFormat("ro-RO", { style: "currency", currency }).format(value);
}

export function ReservationForm({ property, cabin, initialCheckIn = "", initialCheckOut = "", initialGuests = 2, dates, onDatesChange }: {
  property: PublicProperty; cabin: PublicCabin; initialCheckIn?: string; initialCheckOut?: string; initialGuests?: number;
  dates?: StayRange; onDatesChange?: (range: StayRange) => void;
}) {
  //dates are owned by the parent when it passes them, otherwise by this form
  const [ownDates, setOwnDates] = useState<StayRange>({ checkIn: initialCheckIn, checkOut: initialCheckOut });
  const { checkIn, checkOut } = dates ?? ownDates;
  const changeDates = onDatesChange ?? setOwnDates;
  const [guests, setGuests] = useState(String(initialGuests));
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

  const datesValid = useMemo(() => validSearchDates(checkIn, checkOut, Number(guests)), [checkIn, checkOut, guests]);
  //a quote is shown only while the dates and guests are the ones it was calculated for
  const quoteKey = `${checkIn}|${checkOut}|${guests}`;
  const quote = quoted?.key === quoteKey ? quoted.quote : null;

  async function loadQuote() {
    if (!datesValid) {
      setQuoteError("Alege date valide și numărul de oaspeți.");
      return;
    }
    setLoadingQuote(true);
    setQuoteError("");
    setQuoted(null);
    try {
      const from = localDateTimeToIso(checkIn, property.checkInTime, property.timezone);
      const to = localDateTimeToIso(checkOut, property.checkOutTime, property.timezone);
      setQuoted({ key: quoteKey, quote: await getQuote(cabin.id, from, to, Number(guests)) });
    } catch {
      setQuoteError("Nu am putut calcula tariful. Verifică datele sau încearcă din nou.");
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
      setError("Trebuie să accepți termenii, politica de anulare și notificarea de confidențialitate.");
      return;
    }
    if (!datesValid || Number(guests) > cabin.capacity) {
      setError(`Introdu date valide și cel mult ${cabin.capacity} oaspeți.`);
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
        termsVersion: property.termsVersion,
        cancellationPolicyVersion: property.cancellationPolicyVersion,
        termsAccepted: true,
        cancellationPolicyAccepted: true,
        privacyAccepted: true,
      };
      const idempotencyKey = await getReservationIdempotencyKey(cabin.id, payload);
      const response = await createReservation(payload, idempotencyKey);
      clearReservationIdempotencyKey(cabin.id, idempotencyKey);
      setResult(`Cererea a fost trimisă. Status: ${response.status}. Proprietarul va confirma rezervarea, apoi vei primi emailul de confirmare.`);
      //the link is also sent by email, only http links are shown
      if (response.guestReservationUrl && /^https?:\/\//.test(response.guestReservationUrl)) setGuestUrl(response.guestReservationUrl);
    } catch (caught) {
      setError(caught instanceof Error ? caught.message : "Rezervarea nu a putut fi trimisă.");
    } finally {
      setSubmitting(false);
    }
  }

  return <section id="rezervare" className="card p-6 md:p-8">
    <p className="eyebrow">Rezervare directă</p><h2 className="mt-2 text-2xl font-bold text-emerald-950">Planifică-ți sejurul</h2>
    <form onSubmit={submit} className="mt-6 grid gap-5">
      <div className="grid gap-4 sm:grid-cols-2">
        <div className="field"><label htmlFor="check-in">Sosire</label><input id="check-in" type="date" value={checkIn} onChange={(event) => changeDates({ checkIn: event.target.value, checkOut })} required /></div>
        <div className="field"><label htmlFor="check-out">Plecare</label><input id="check-out" type="date" value={checkOut} onChange={(event) => changeDates({ checkIn, checkOut: event.target.value })} required /></div>
        <div className="field"><label htmlFor="guest-count">Număr oaspeți</label><input id="guest-count" type="number" min="1" max={cabin.capacity} value={guests} onChange={(event) => setGuests(event.target.value)} required /></div>
        <div className="field"><label htmlFor="arrival-time">Ora estimată de sosire</label><input id="arrival-time" type="time" value={arrivalTime} onChange={(event) => setArrivalTime(event.target.value)} /></div>
      </div>
      <button className="button button-secondary justify-self-start" type="button" onClick={loadQuote} disabled={loadingQuote || !datesValid}>
        {loadingQuote ? "Se calculează…" : "Calculează prețul"}
      </button>
      {quoteError && <p className="error" role="alert">{quoteError}</p>}
      {quote && <div className="notice" aria-label="Defalcarea prețului">
        <h3 className="font-bold">Estimare pentru {quote.nights} nopți</h3>
        <dl className="mt-3 grid gap-2 text-sm">
          <div className="flex justify-between"><dt>Cazare</dt><dd>{money(quote.accommodation, quote.currency)}</dd></div>
          {quote.longStayDiscount !== 0 && <div className="flex justify-between"><dt>Reducere sejur</dt><dd>−{money(quote.longStayDiscount, quote.currency)}</dd></div>}
          {quote.extraGuests !== 0 && <div className="flex justify-between"><dt>Oaspeți suplimentari</dt><dd>{money(quote.extraGuests, quote.currency)}</dd></div>}
          {quote.cleaningFee !== 0 && <div className="flex justify-between"><dt>Curățenie</dt><dd>{money(quote.cleaningFee, quote.currency)}</dd></div>}
          <div className="flex justify-between border-t border-emerald-200 pt-2 text-base font-bold"><dt>Total estimat</dt><dd>{money(quote.total, quote.currency)}</dd></div>
        </dl>
      </div>}
      <div className="grid gap-4 sm:grid-cols-2">
        <div className="field"><label htmlFor="guest-name">Nume complet</label><input id="guest-name" autoComplete="name" maxLength={160} value={name} onChange={(event) => setName(event.target.value)} required /></div>
        <div className="field"><label htmlFor="guest-email">Email</label><input id="guest-email" type="email" autoComplete="email" maxLength={254} value={email} onChange={(event) => setEmail(event.target.value)} required /></div>
      </div>
      <div className="field"><label htmlFor="guest-notes">Observații pentru gazdă (opțional)</label><textarea id="guest-notes" rows={3} maxLength={2000} value={notes} onChange={(event) => setNotes(event.target.value)} /></div>
      <div className="field"><label htmlFor="payment-method">Metodă de plată</label><select id="payment-method" value={paymentMethod} onChange={(event) => setPaymentMethod(event.target.value as typeof paymentMethod)} required>
        {property.paymentMethods.map((method) => <option key={method.method} value={method.method}>{method.method === "CASH" ? "Numerar" : method.method === "BANK_TRANSFER" ? "Transfer bancar" : "Revolut"}</option>)}
      </select></div>
      {property.paymentMethods.find((item) => item.method === paymentMethod)?.instructions && <p className="text-sm text-stone-600">Instrucțiuni de plată: {property.paymentMethods.find((item) => item.method === paymentMethod)?.instructions}</p>}
      <div className="notice text-sm leading-6"><h3 className="font-bold">Termeni ({property.termsVersion})</h3><p className="mt-1 whitespace-pre-wrap">{property.termsText}</p>
        <label className="mt-3 flex items-start gap-3"><input type="checkbox" checked={acceptedTerms} onChange={(event) => setAcceptedTerms(event.target.checked)} required /><span>Accept termenii sejurului.</span></label>
      </div>
      <div className="notice text-sm leading-6"><h3 className="font-bold">Politica de anulare ({property.cancellationPolicyVersion})</h3><p className="mt-1 whitespace-pre-wrap">{property.cancellationPolicy}</p>
        <label className="mt-3 flex items-start gap-3"><input type="checkbox" checked={acceptedPolicy} onChange={(event) => setAcceptedPolicy(event.target.checked)} required /><span>Accept politica de anulare.</span></label>
      </div>
      <div className="notice text-sm leading-6"><h3 className="font-bold">Datele tale personale</h3><p className="mt-1">Folosim numele și emailul tău doar pentru această rezervare, iar după perioada de păstrare sunt anonimizate.</p>
        <label className="mt-3 flex items-start gap-3"><input type="checkbox" checked={acceptedPrivacy} onChange={(event) => setAcceptedPrivacy(event.target.checked)} required /><span>Accept <a className="underline" href="/confidentialitate" target="_blank" rel="noreferrer">notificarea de confidențialitate</a>.</span></label>
      </div>
      {error && <p className="error" role="alert">{error}</p>}{result && <p className="notice" role="status">{result}</p>}
      {guestUrl && <div className="notice text-sm leading-6"><p>Poți urmări cererea oricând pe pagina ei. Păstrează adresa privată; o primești și pe email.</p>
        <a className="button mt-3 inline-block" href={guestUrl}>Vezi cererea de rezervare</a></div>}
      <p className="text-xs leading-5 text-stone-600">Plata este offline. Trimiterea cererii nu înseamnă că plata a fost efectuată. Rezervarea devine confirmată numai după aprobarea proprietarului.</p>
      <button className="button w-full sm:w-auto" type="submit" disabled={submitting}>{submitting ? "Se trimite…" : "Trimite cererea de rezervare"}</button>
    </form>
  </section>;
}
