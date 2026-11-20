import Link from "next/link";
import { SearchForm } from "@/components/public/SearchForm";
import { CabinCard } from "@/components/public/CabinCard";
import { serverGet } from "@/lib/api/client";
import type { PublicCabin } from "@/lib/api/types";
import { getTranslator } from "@/lib/i18n/server";

export const dynamic = "force-dynamic";

export default async function SearchPage({ params, searchParams }: {
  params: Promise<{ slug: string }>;
  searchParams: Promise<{ checkIn?: string; checkOut?: string; guests?: string }>;
}) {
  const [{ slug }, query] = await Promise.all([params, searchParams]);
  const { t } = await getTranslator();
  let cabins: PublicCabin[] = [];
  let error = "";
  if (query.checkIn && query.checkOut && query.guests) {
    try {
      const search = new URLSearchParams({ checkIn: query.checkIn, checkOut: query.checkOut, guests: query.guests });
      cabins = await serverGet<PublicCabin[]>(`/public/properties/${encodeURIComponent(slug)}/search?${search}`);
    } catch {
      error = t("search.error");
    }
  }
  return <main className="container py-10 md:py-14"><Link className="text-sm font-bold text-emerald-900 underline" href={`/p/${encodeURIComponent(slug)}`}>{t("search.back")}</Link>
    <h1 className="font-display mt-5 text-3xl font-semibold text-emerald-950">{t("search.title")}</h1><div className="mt-6 rounded-2xl border border-stone-200 bg-white p-5 md:p-7"><SearchForm slug={slug} compact /></div>
    {query.checkIn && query.checkOut && query.guests ? <section className="mt-10"><p className="font-semibold text-stone-600">{t("search.results", { checkIn: query.checkIn, checkOut: query.checkOut, guests: query.guests })}</p>
      {error ? <p role="alert" className="error mt-4 rounded-xl bg-white p-5">{error}</p> : cabins.length ? <div className="mt-5 grid gap-6 md:grid-cols-2 lg:grid-cols-3">{cabins.map((cabin) => <CabinCard key={cabin.id} cabin={cabin} />)}</div> : <div className="notice mt-5">{t("search.empty")}</div>}
    </section> : <div className="notice mt-8">{t("search.prompt")}</div>}
  </main>;
}
