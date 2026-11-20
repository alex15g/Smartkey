import Image from "next/image";
import Link from "next/link";
import { notFound } from "next/navigation";
import { SearchForm } from "@/components/public/SearchForm";
import type { Metadata } from "next";
import { getPublicCabins, getPublicProperty } from "@/lib/api/public-data";
import type { PublicCabin, PublicProperty } from "@/lib/api/types";
import { hasMessage } from "@/lib/i18n";
import { getTranslator } from "@/lib/i18n/server";
import { metaDescription } from "@/lib/seo";

export const dynamic = "force-dynamic";

export async function generateMetadata({ params }: { params: Promise<{ slug: string }> }): Promise<Metadata> {
  const { slug } = await params;
  const { t } = await getTranslator();
  try {
    const property = await getPublicProperty(slug);
    const description = metaDescription(property.description) || t("meta.property.fallback", { location: property.location });
    const path = `/p/${encodeURIComponent(slug)}`;
    return { title: property.name, description, alternates: { canonical: path },
      openGraph: { title: property.name, description, url: path, type: "website" } };
  } catch {
    return { title: t("meta.notFound"), robots: { index: false, follow: false } };
  }
}

export default async function PropertyPage({ params }: { params: Promise<{ slug: string }> }) {
  const { slug } = await params;
  const { t } = await getTranslator();
  let property: PublicProperty;
  let cabins: PublicCabin[];
  try {
    [property, cabins] = await Promise.all([
      getPublicProperty(slug),
      getPublicCabins(slug),
    ]);
  } catch {
    notFound();
  }
  const featuredIds = new Set(property.featuredCabins.map((cabin) => cabin.id));
  const featured = cabins.filter((cabin) => featuredIds.has(cabin.id));
  return <main>
    <section className="surface-dark bg-emerald-950 py-14 text-white md:py-24">
      <div className="container grid gap-10 lg:grid-cols-[1fr_.8fr] lg:items-center">
        <div><h1 className="font-display text-4xl font-semibold leading-[1.1] md:text-6xl">{property.name}</h1><p className="mt-3 text-lg text-emerald-100">{t("property.stayIn", { location: property.location })}</p>
          <p className="mt-5 max-w-2xl whitespace-pre-wrap text-lg leading-8 text-emerald-50">{property.description}</p>
          <div className="mt-4 flex flex-wrap gap-x-6 gap-y-2 text-sm text-emerald-100">
            <a className="underline underline-offset-4" target="_blank" rel="noreferrer"
              href={`https://www.openstreetmap.org/search?query=${encodeURIComponent(property.location)}`}>{t("property.openMap")}</a>
            <Link className="underline underline-offset-4" href={`/p/${encodeURIComponent(slug)}/contact`}>{t("property.contactLink")}</Link>
          </div>
          <p className="mt-5 text-emerald-100">{t("property.times", { checkIn: property.checkInTime, checkOut: property.checkOutTime, timezone: property.timezone })}</p>
          <div className="mt-7 flex flex-wrap gap-4 text-sm">{property.publicEmail && <a className="underline underline-offset-4" href={`mailto:${property.publicEmail}`}>{property.publicEmail}</a>}{property.publicPhone && <a className="underline underline-offset-4" href={`tel:${property.publicPhone}`}>{property.publicPhone}</a>}</div>
        </div>
        <div className="rounded-2xl bg-white p-6 text-stone-900 shadow-xl md:p-8"><p className="mb-5 text-lg font-bold">{t("property.findStay")}</p><SearchForm slug={slug} /></div>
      </div>
    </section>
    <section className="container py-16">
      <div className="flex flex-wrap items-end justify-between gap-4"><h2 className="font-display text-3xl font-semibold text-emerald-950">{t("property.featured")}</h2><Link className="font-bold text-emerald-900 underline underline-offset-4" href={`/p/${encodeURIComponent(slug)}/search`}>{t("property.availability")}</Link></div>
      {featured.length ? <div className="mt-8 grid gap-6 md:grid-cols-2 lg:grid-cols-3">{featured.map((cabin) => {
        const photo = cabin.photos[0]?.url;
        return <article key={cabin.id} className="card card-link">
          <Link href={`/p/${encodeURIComponent(slug)}/cabins/${encodeURIComponent(cabin.id)}`} className="card-media relative block aspect-[4/3] overflow-hidden bg-stone-200">
            {photo ? <Image src={photo} alt={cabin.name} fill unoptimized className="object-cover" /> : <span className="flex h-full items-center justify-center text-stone-500">{t("cabin.photoUnavailable")}</span>}
          </Link>
          <div className="p-5"><h3 className="font-display text-xl font-semibold text-emerald-950">{cabin.name}</h3><p className="mt-2 line-clamp-2 text-sm leading-6 text-stone-600">{cabin.description}</p><p className="mt-3 text-sm">{t("cabin.upTo", { count: cabin.capacity })}</p></div>
        </article>;
      })}</div> : <div className="notice notice-empty mt-8">{t("property.noFeatured")}</div>}
    </section>
    <section className="container pb-16"><div className="rounded-2xl border border-stone-200 bg-white p-6 md:p-10"><h2 className="font-display text-2xl font-semibold text-emerald-950">{t("property.bookingInfo")}</h2><div className="mt-5 grid gap-8 md:grid-cols-2"><div><h3 className="font-bold">{t("property.terms", { version: property.termsVersion })}</h3><p className="mt-2 whitespace-pre-wrap text-sm leading-6 text-stone-600">{property.termsText}</p></div><div><h3 className="font-bold">{t("property.cancellation", { version: property.cancellationPolicyVersion })}</h3><p className="mt-2 whitespace-pre-wrap text-sm leading-6 text-stone-600">{property.cancellationPolicy}</p></div></div>
        {property.paymentMethods.length > 0 && <div className="mt-7"><h3 className="font-bold">{t("property.paymentMethods")}</h3><ul className="mt-2 grid gap-3 sm:grid-cols-2">{property.paymentMethods.map((method) => { const key = `pay.${method.method}`; return <li key={method.method} className="rounded-xl bg-stone-50 p-4 text-sm"><strong>{hasMessage(key) ? t(key) : method.method}</strong><p className="mt-1 whitespace-pre-wrap text-stone-600">{method.instructions}</p></li>; })}</ul><p className="mt-3 text-xs text-stone-500">{t("property.paymentNote")}</p></div>}
      </div></section>
  </main>;
}
