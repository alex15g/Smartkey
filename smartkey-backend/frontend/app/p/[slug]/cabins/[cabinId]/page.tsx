import Link from "next/link";
import { notFound } from "next/navigation";
import { AvailabilityCalendar } from "@/components/public/AvailabilityCalendar";
import { CabinGallery } from "@/components/public/CabinGallery";
import { ReservationForm } from "@/components/public/ReservationForm";
import { serverGet } from "@/lib/api/client";
import type { PublicCabin, PublicProperty } from "@/lib/api/types";

export const dynamic = "force-dynamic";

export default async function CabinPage({ params, searchParams }: {
  params: Promise<{ slug: string; cabinId: string }>;
  searchParams: Promise<{ checkIn?: string; checkOut?: string; guests?: string }>;
}) {
  const [{ slug, cabinId }, query] = await Promise.all([params, searchParams]);
  let cabin: PublicCabin;
  let property: PublicProperty;
  try {
    [cabin, property] = await Promise.all([
      serverGet<PublicCabin>(`/public/properties/${encodeURIComponent(slug)}/cabins/${encodeURIComponent(cabinId)}`),
      serverGet<PublicProperty>(`/public/properties/${encodeURIComponent(slug)}`),
    ]);
  } catch {
    notFound();
  }
  return <main className="container py-10 md:py-14">
    <Link className="text-sm font-bold text-emerald-900 underline underline-offset-4" href={`/p/${encodeURIComponent(slug)}`}>← Înapoi la {property.name}</Link>
    <div className="mt-6 grid gap-10 lg:grid-cols-[1.1fr_.9fr]">
      <div><CabinGallery name={cabin.name} photos={cabin.photos} /><p className="eyebrow mt-8">{cabin.location}</p><h1 className="mt-2 text-4xl font-bold text-emerald-950">{cabin.name}</h1><p className="mt-3 text-stone-600">Până la {cabin.capacity} oaspeți</p>
        <p className="mt-5 whitespace-pre-wrap leading-7 text-stone-700">{cabin.description}</p>
        {cabin.facilities.length > 0 && <section className="mt-8"><h2 className="text-xl font-bold">Facilități</h2><ul className="mt-3 flex flex-wrap gap-2">{cabin.facilities.map((facility) => <li key={facility} className="rounded-full bg-white px-4 py-2 text-sm">{facility}</li>)}</ul></section>}
        {cabin.houseRules && <section className="mt-8"><h2 className="text-xl font-bold">Reguli ale cabanei</h2><p className="mt-2 whitespace-pre-wrap leading-7 text-stone-600">{cabin.houseRules}</p></section>}
        <div className="mt-8"><AvailabilityCalendar slug={slug} cabinId={cabin.id} timezone={cabin.timezone} /></div>
      </div>
      <div><ReservationForm property={property} cabin={cabin} initialCheckIn={query.checkIn ?? ""} initialCheckOut={query.checkOut ?? ""} initialGuests={Number(query.guests ?? 2)} /></div>
    </div>
  </main>;
}
