"use client";

import { useRouter } from "next/navigation";
import { useState, useSyncExternalStore, type FormEvent } from "react";
import { validSearchDates } from "@/lib/booking";
import { addCalendarDays } from "@/lib/calendar-dates";
import { useT } from "@/lib/i18n/context";
import { checkOutNotAfterCheckIn } from "@/lib/stay-range";

//the initial values come from the url, so a results page shows the search that produced it
export function SearchForm({ slug, compact = false, initialCheckIn = "", initialCheckOut = "", initialGuests = "2" }: {
  slug: string; compact?: boolean; initialCheckIn?: string; initialCheckOut?: string; initialGuests?: string;
}) {
  const router = useRouter();
  const t = useT();
  const [checkIn, setCheckIn] = useState(initialCheckIn);
  const [checkOut, setCheckOut] = useState(initialCheckOut);
  const [guests, setGuests] = useState(initialGuests);
  const [error, setError] = useState("");
  //false in the server html, true once the client has hydrated, so the inputs are not used before react is ready
  const ready = useSyncExternalStore(subscribeToNothing, () => true, () => false);

  const reversedDates = checkOutNotAfterCheckIn(checkIn, checkOut);

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (reversedDates) {
      setError("");
      return;
    }
    if (!validSearchDates(checkIn, checkOut, Number(guests))) {
      setError(t("search.invalid"));
      return;
    }
    setError("");
    router.push(`/p/${encodeURIComponent(slug)}/search?${new URLSearchParams({ checkIn, checkOut, guests })}`);
  }

  return <form noValidate onSubmit={submit} className={`grid gap-3 ${compact ? "md:grid-cols-[1fr_1fr_140px_auto]" : "sm:grid-cols-2 lg:grid-cols-[1fr_1fr_160px_auto]"}`}>
    <div className="field"><label htmlFor="search-check-in">{t("search.checkIn")}</label><input id="search-check-in" type="date" value={checkIn} onChange={(event) => setCheckIn(event.target.value)} disabled={!ready} required /></div>
    <div className="field"><label htmlFor="search-check-out">{t("search.checkOut")}</label>
      <input id="search-check-out" type="date" value={checkOut} min={checkIn ? addCalendarDays(checkIn, 1) : undefined}
        aria-invalid={reversedDates || undefined} aria-describedby={reversedDates ? "search-check-out-error" : undefined}
        onChange={(event) => setCheckOut(event.target.value)} disabled={!ready} required />
      {reversedDates && <p className="error text-sm" id="search-check-out-error" role="alert">{t("search.checkOutAfter")}</p>}</div>
    <div className="field"><label htmlFor="search-guests">{t("search.guests")}</label><input id="search-guests" type="number" min="1" max="30" value={guests} onChange={(event) => setGuests(event.target.value)} disabled={!ready} required /></div>
    <div className="flex items-end"><button className="button w-full" type="submit" disabled={!ready}>{t("search.submit")}</button></div>
    {error && <p className="error text-sm sm:col-span-2 lg:col-span-4" role="alert">{error}</p>}
  </form>;
}

function subscribeToNothing() {
  return () => undefined;
}
