import Image from "next/image";
import Link from "next/link";
import { notFound } from "next/navigation";
import { CabinCard } from "@/components/public/CabinCard";
import { RidgeScene } from "@/components/public/RidgeScene";
import { SearchForm } from "@/components/public/SearchForm";
import type { Metadata } from "next";
import { getPublicCabins, getPublicProperty } from "@/lib/api/public-data";
import type { PublicCabin, PublicProperty } from "@/lib/api/types";
import { hasMessage } from "@/lib/i18n";
import { getTranslator } from "@/lib/i18n/server";
import { metaDescription } from "@/lib/seo";
import { shortTime } from "@/lib/time-options";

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
  //without featured cabins every active cabin is shown, so a visitor never lands on an empty page
  const shown = featured.length ? featured : cabins;
  //the hero borrows the first photo of the first cabin on show, the page still works without any photo
  const heroSource = shown[0];
  const heroPhoto = heroSource?.photos[0]?.url;
  //a long description is teased in the hero and told in full further down
  const longDescription = property.description.length > 260;
  return <main className="public-surface">
    <section className="stay-hero">
      <div className="container stay-hero-grid">
        <div className="stay-hero-copy">
          <p className="kicker">{t("property.stayIn", { location: property.location })}</p>
          <h1 className="font-display stay-hero-title mt-4">{property.name}</h1>
          <p className={`mt-6 max-w-[56ch] whitespace-pre-wrap text-lg leading-8 text-stone-700${longDescription ? " line-clamp-4" : ""}`}>{property.description}</p>
          <div className="stay-hero-facts mt-7">
            <span>{t("property.times", { checkIn: shortTime(property.checkInTime), checkOut: shortTime(property.checkOutTime), timezone: property.timezone })}</span>
            <a className="text-link" target="_blank" rel="noreferrer"
              href={`https://www.openstreetmap.org/search?query=${encodeURIComponent(property.location)}`}>{t("property.openMap")}</a>
            <Link className="text-link" href={`/p/${encodeURIComponent(slug)}/contact`}>{t("property.contactLink")}</Link>
            {(property.publicEmail || property.publicPhone) && <span className="stay-hero-contact">
              {property.publicEmail && <a className="text-link" href={`mailto:${property.publicEmail}`}>{property.publicEmail}</a>}
              {property.publicEmail && property.publicPhone && <span aria-hidden="true">·</span>}
              {property.publicPhone && <a className="text-link" href={`tel:${property.publicPhone}`}>{property.publicPhone}</a>}
            </span>}
          </div>
        </div>
        <div className="stay-hero-media">
          {heroPhoto ? <Image src={heroPhoto} alt={t("property.heroAlt", { name: heroSource.name })} fill unoptimized priority className="object-cover" />
            : <RidgeScene className="h-full w-full" />}
        </div>
      </div>
      <div className="container"><div className="stay-search card"><p className="stay-search-title">{t("property.findStay")}</p><SearchForm slug={slug} /></div></div>
    </section>
    {longDescription && <section className="container pt-16"><h2 className="font-display sub-title">{t("property.about")}</h2>
      <p className="mt-4 max-w-[68ch] whitespace-pre-wrap text-lg leading-8 text-stone-700">{property.description}</p></section>}
    <section className="container pt-20">
      <div className="flex flex-col items-start gap-2 sm:flex-row sm:items-end sm:justify-between sm:gap-4"><h2 className="font-display section-title">{featured.length ? t("property.featured") : t("property.ourCabins")}</h2><Link className="text-link" href={`/p/${encodeURIComponent(slug)}/search`}>{t("property.availability")}</Link></div>
      {shown.length ? <div className="mt-8 grid gap-8 md:grid-cols-2 lg:grid-cols-3">
        {shown.map((cabin) => <CabinCard key={cabin.id} cabin={cabin} headingLevel={3} availabilityAction />)}
      </div> : <div className="notice notice-empty mt-8">{t("property.noFeatured")}</div>}
    </section>
    <section className="container pt-20"><h2 className="font-display sub-title">{t("property.bookingInfo")}</h2>
      <div className="mt-6 grid gap-x-12 md:grid-cols-2">
        <details className="fold border-t border-[var(--line)] py-3"><summary>{t("property.terms")}</summary><p className="mt-3 whitespace-pre-wrap text-sm leading-6 text-stone-600">{property.termsText}</p></details>
        <details className="fold border-t border-[var(--line)] py-3"><summary>{t("property.cancellation")}</summary><p className="mt-3 whitespace-pre-wrap text-sm leading-6 text-stone-600">{property.cancellationPolicy}</p></details>
      </div>
      {property.paymentMethods.length > 0 && <div className="mt-8"><h3 className="font-semibold">{t("property.paymentMethods")}</h3><ul className="mt-3 grid gap-x-12 md:grid-cols-2">{property.paymentMethods.map((method) => { const key = `pay.${method.method}`; return <li key={method.method} className="border-t border-[var(--line)] py-4 text-sm"><strong>{hasMessage(key) ? t(key) : method.method}</strong><p className="mt-1 whitespace-pre-wrap text-stone-600">{method.instructions}</p></li>; })}</ul><p className="mt-3 text-xs text-stone-500">{t("property.paymentNote")}</p></div>}
    </section>
  </main>;
}
