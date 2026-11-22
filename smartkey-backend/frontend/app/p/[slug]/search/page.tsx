import Link from "next/link";
import type { Metadata } from "next";
import { SearchForm } from "@/components/public/SearchForm";
import { CabinCard, type StayTotal } from "@/components/public/CabinCard";
import { serverGet } from "@/lib/api/client";
import type { PriceQuote, PublicCabin } from "@/lib/api/types";
import { formatStayRange, localDateTimeToIso, validSearchDates } from "@/lib/booking";
import { getTranslator } from "@/lib/i18n/server";

export const dynamic = "force-dynamic";

const ISO_DATE = /^\d{4}-\d{2}-\d{2}$/;

export async function generateMetadata(): Promise<Metadata> {
  const { t } = await getTranslator();
  return { title: t("meta.search.title") };
}

//a missing price only hides the total, the cabin is still listed
async function stayTotal(cabin: PublicCabin, checkIn: string, checkOut: string, guests: string): Promise<StayTotal | null> {
  try {
    const query = new URLSearchParams({
      checkIn: localDateTimeToIso(checkIn, cabin.checkInTime, cabin.timezone),
      checkOut: localDateTimeToIso(checkOut, cabin.checkOutTime, cabin.timezone),
      guests,
    });
    const quote = await serverGet<PriceQuote>(`/public/cabins/${encodeURIComponent(cabin.id)}/quote?${query}`);
    return { total: quote.total, currency: quote.currency, nights: quote.nights };
  } catch {
    return null;
  }
}

export default async function SearchPage({ params, searchParams }: {
  params: Promise<{ slug: string }>;
  searchParams: Promise<{ checkIn?: string; checkOut?: string; guests?: string }>;
}) {
  const [{ slug }, query] = await Promise.all([params, searchParams]);
  const { locale, t } = await getTranslator();
  //only well formed values reach the form and the api
  const checkIn = ISO_DATE.test(query.checkIn ?? "") ? query.checkIn as string : "";
  const checkOut = ISO_DATE.test(query.checkOut ?? "") ? query.checkOut as string : "";
  const guests = /^\d{1,2}$/.test(query.guests ?? "") ? query.guests as string : "";
  const searched = Boolean(query.checkIn && query.checkOut && query.guests);
  let cabins: PublicCabin[] = [];
  let totals: (StayTotal | null)[] = [];
  let error = "";
  if (searched) {
    try {
      const search = new URLSearchParams({ checkIn: query.checkIn as string, checkOut: query.checkOut as string, guests: query.guests as string });
      cabins = await serverGet<PublicCabin[]>(`/public/properties/${encodeURIComponent(slug)}/search?${search}`);
      if (validSearchDates(checkIn, checkOut, Number(guests))) {
        totals = await Promise.all(cabins.map((cabin) => stayTotal(cabin, checkIn, checkOut, guests)));
      }
    } catch {
      error = t("search.error");
    }
  }
  const stayQuery = checkIn && checkOut && guests ? new URLSearchParams({ checkIn, checkOut, guests }).toString() : "";
  return <main className="container py-10 md:py-14"><Link className="text-sm font-bold text-emerald-900 underline" href={`/p/${encodeURIComponent(slug)}`}>{t("search.back")}</Link>
    <h1 className="font-display mt-5 text-3xl font-semibold text-emerald-950">{t("search.title")}</h1><div className="mt-6 rounded-2xl border border-stone-200 bg-white p-5 md:p-7">
      <SearchForm slug={slug} compact initialCheckIn={checkIn} initialCheckOut={checkOut} initialGuests={guests || "2"} /></div>
    {searched ? <section className="mt-10"><p className="font-semibold text-stone-600">{t("search.results", {
      range: checkIn && checkOut ? formatStayRange(checkIn, checkOut, locale) : `${query.checkIn} – ${query.checkOut}`, guests: query.guests as string })}</p>
      {error ? <p role="alert" className="error mt-4 rounded-xl bg-white p-5">{error}</p> : cabins.length ? <div className="mt-5 grid gap-6 md:grid-cols-2 lg:grid-cols-3">{cabins.map((cabin, index) => <CabinCard key={cabin.id} cabin={cabin} stay={totals[index]} stayQuery={stayQuery} />)}</div> : <div className="notice mt-5">{t("search.empty")}</div>}
    </section> : <div className="notice mt-8">{t("search.prompt")}</div>}
  </main>;
}
