"use client";

import { useRouter } from "next/navigation";
import { useState, useSyncExternalStore, type FormEvent } from "react";
import { validSearchDates } from "@/lib/booking";
import { useT } from "@/lib/i18n/context";

export function SearchForm({ slug, compact = false }: { slug: string; compact?: boolean }) {
  const router = useRouter();
  const t = useT();
  const [checkIn, setCheckIn] = useState("");
  const [checkOut, setCheckOut] = useState("");
  const [guests, setGuests] = useState("2");
  const [error, setError] = useState("");
  //false in the server html, true once the client has hydrated, so the inputs are not used before react is ready
  const ready = useSyncExternalStore(subscribeToNothing, () => true, () => false);

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!validSearchDates(checkIn, checkOut, Number(guests))) {
      setError(t("search.invalid"));
      return;
    }
    setError("");
    router.push(`/p/${encodeURIComponent(slug)}/search?${new URLSearchParams({ checkIn, checkOut, guests })}`);
  }

  return <form noValidate onSubmit={submit} className={`grid gap-3 ${compact ? "md:grid-cols-[1fr_1fr_140px_auto]" : "sm:grid-cols-2 lg:grid-cols-[1fr_1fr_160px_auto]"}`}>
    <div className="field"><label htmlFor="search-check-in">{t("search.checkIn")}</label><input id="search-check-in" type="date" value={checkIn} onChange={(event) => setCheckIn(event.target.value)} disabled={!ready} required /></div>
    <div className="field"><label htmlFor="search-check-out">{t("search.checkOut")}</label><input id="search-check-out" type="date" value={checkOut} onChange={(event) => setCheckOut(event.target.value)} disabled={!ready} required /></div>
    <div className="field"><label htmlFor="search-guests">{t("search.guests")}</label><input id="search-guests" type="number" min="1" max="30" value={guests} onChange={(event) => setGuests(event.target.value)} disabled={!ready} required /></div>
    <div className="flex items-end"><button className="button w-full" type="submit" disabled={!ready}>{t("search.submit")}</button></div>
    {error && <p className="error text-sm sm:col-span-2 lg:col-span-4" role="alert">{error}</p>}
  </form>;
}

function subscribeToNothing() {
  return () => undefined;
}
