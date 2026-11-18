import Link from "next/link";
import { SearchForm } from "@/components/public/SearchForm";
import { CabinCard } from "@/components/public/CabinCard";
import { serverGet } from "@/lib/api/client";
import type { PublicCabin } from "@/lib/api/types";

export const dynamic = "force-dynamic";

export default async function SearchPage({ params, searchParams }: {
  params: Promise<{ slug: string }>;
  searchParams: Promise<{ checkIn?: string; checkOut?: string; guests?: string }>;
}) {
  const [{ slug }, query] = await Promise.all([params, searchParams]);
  let cabins: PublicCabin[] = [];
  let error = "";
  if (query.checkIn && query.checkOut && query.guests) {
    try {
      const search = new URLSearchParams({ checkIn: query.checkIn, checkOut: query.checkOut, guests: query.guests });
      cabins = await serverGet<PublicCabin[]>(`/public/properties/${encodeURIComponent(slug)}/search?${search}`);
    } catch {
      error = "Nu am putut verifica disponibilitatea. Verifică datele și încearcă din nou.";
    }
  }
  return <main className="container py-10 md:py-14"><Link className="text-sm font-bold text-emerald-900 underline" href={`/p/${encodeURIComponent(slug)}`}>← Pagina proprietății</Link>
    <h1 className="mt-5 text-3xl font-bold text-emerald-950">Caută o cabană</h1><div className="mt-6 rounded-2xl bg-white p-5 md:p-7"><SearchForm slug={slug} compact /></div>
    {query.checkIn && query.checkOut && query.guests ? <section className="mt-10"><p className="eyebrow">Rezultate pentru {query.checkIn} – {query.checkOut} · {query.guests} oaspeți</p>
      {error ? <p role="alert" className="error mt-4 rounded-xl bg-white p-5">{error}</p> : cabins.length ? <div className="mt-5 grid gap-6 md:grid-cols-2 lg:grid-cols-3">{cabins.map((cabin) => <CabinCard key={cabin.id} cabin={cabin} />)}</div> : <div className="notice mt-5">Nu am găsit cabane active disponibile pentru perioada și numărul de oaspeți selectat.</div>}
    </section> : <div className="notice mt-8">Alege datele și numărul de oaspeți pentru a căuta.</div>}
  </main>;
}
