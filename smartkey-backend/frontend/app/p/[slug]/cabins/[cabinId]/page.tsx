import Link from "next/link";
import { notFound } from "next/navigation";
import { CabinBooking } from "@/components/public/CabinBooking";
import { CabinGallery } from "@/components/public/CabinGallery";
import { FacilityIcon } from "@/components/public/FacilityIcon";
import type { Metadata } from "next";
import { getPublicCabin, getPublicExtras, getPublicProperty } from "@/lib/api/public-data";
import type { PublicCabin, PublicExtra, PublicProperty } from "@/lib/api/types";
import { getTranslator } from "@/lib/i18n/server";
import { metaDescription } from "@/lib/seo";

export const dynamic = "force-dynamic";

export async function generateMetadata({ params }: { params: Promise<{ slug: string; cabinId: string }> }): Promise<Metadata> {
  const { slug, cabinId } = await params;
  const { t } = await getTranslator();
  try {
    const [cabin, property] = await Promise.all([getPublicCabin(slug, cabinId), getPublicProperty(slug)]);
    const description = metaDescription(cabin.description)
      || t("meta.cabin.fallback", { name: cabin.name, count: cabin.capacity, location: cabin.location });
    const path = `/p/${encodeURIComponent(slug)}/cabins/${encodeURIComponent(cabinId)}`;
    const image = cabin.photos[0]?.url;
    //a cabin named like its property would repeat the same words in the tab
    const title = cabin.name.trim() === property.name.trim() ? cabin.name : `${cabin.name} · ${property.name}`;
    return { title, description, alternates: { canonical: path },
      openGraph: { title: cabin.name, description, url: path, type: "website", ...(image ? { images: [image] } : {}) } };
  } catch {
    return { title: t("meta.notFound"), robots: { index: false, follow: false } };
  }
}

export default async function CabinPage({ params, searchParams }: {
  params: Promise<{ slug: string; cabinId: string }>;
  searchParams: Promise<{ checkIn?: string; checkOut?: string; guests?: string }>;
}) {
  const [{ slug, cabinId }, query] = await Promise.all([params, searchParams]);
  const { t } = await getTranslator();
  let cabin: PublicCabin;
  let property: PublicProperty;
  let extras: PublicExtra[];
  try {
    [cabin, property, extras] = await Promise.all([
      getPublicCabin(slug, cabinId),
      getPublicProperty(slug),
      getPublicExtras(cabinId),
    ]);
  } catch {
    notFound();
  }
  return <main className="container py-10 md:py-14">
    <Link className="text-sm font-bold text-emerald-900 underline underline-offset-4" href={`/p/${encodeURIComponent(slug)}`}>{t("cabin.back", { name: property.name })}</Link>
    <div className="mt-6 grid gap-10 lg:grid-cols-[1.1fr_.9fr]">
      <div><CabinGallery name={cabin.name} photos={cabin.photos} /><h1 className="font-display mt-8 text-4xl font-semibold leading-tight text-emerald-950">{cabin.name}</h1><p className="mt-2 text-stone-600">{cabin.location} · {t("cabin.upTo", { count: cabin.capacity })}</p>
        <p className="mt-5 max-w-[68ch] whitespace-pre-wrap leading-7 text-stone-700">{cabin.description}</p>
        {cabin.facilities.length > 0 && <section className="mt-8"><h2 className="text-xl font-bold">{t("cabin.facilities")}</h2><ul className="mt-3 flex flex-wrap gap-2">{cabin.facilities.map((facility) => <li key={facility} className="flex items-center gap-2 rounded-full border border-stone-200 bg-white px-4 py-2 text-sm"><FacilityIcon facility={facility} />{facility}</li>)}</ul></section>}
        {cabin.houseRules && <section className="mt-8"><h2 className="text-xl font-bold">{t("cabin.rules")}</h2><p className="mt-2 whitespace-pre-wrap leading-7 text-stone-600">{cabin.houseRules}</p></section>}
        <section className="mt-8"><h2 className="text-xl font-bold">{t("cabin.location")}</h2><p className="mt-2 text-stone-600">{cabin.location}</p>
          <a className="mt-2 inline-flex font-bold text-emerald-900 underline underline-offset-4" target="_blank" rel="noreferrer"
            href={`https://www.openstreetmap.org/search?query=${encodeURIComponent(cabin.location)}`}>{t("property.openMap")}</a></section>
      </div>
      <div><CabinBooking property={property} cabin={cabin} extras={extras} initialCheckIn={query.checkIn ?? ""} initialCheckOut={query.checkOut ?? ""} initialGuests={Number(query.guests ?? 2)} /></div>
    </div>
  </main>;
}
