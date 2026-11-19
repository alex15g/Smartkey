import type { Metadata } from "next";
import Link from "next/link";
import { notFound } from "next/navigation";
import { getPublicProperty } from "@/lib/api/public-data";
import type { PublicProperty } from "@/lib/api/types";
import { getTranslator } from "@/lib/i18n/server";

export const dynamic = "force-dynamic";

export async function generateMetadata({ params }: { params: Promise<{ slug: string }> }): Promise<Metadata> {
  const { slug } = await params;
  const { t } = await getTranslator();
  try {
    const property = await getPublicProperty(slug);
    const path = `/p/${encodeURIComponent(slug)}/contact`;
    return { title: `${t("meta.contact.title")} · ${property.name}`, description: t("meta.contact.description", { name: property.name }),
      alternates: { canonical: path } };
  } catch {
    return { title: t("meta.notFound"), robots: { index: false, follow: false } };
  }
}

export default async function ContactPage({ params }: { params: Promise<{ slug: string }> }) {
  const { slug } = await params;
  const { t } = await getTranslator();
  let property: PublicProperty;
  try {
    property = await getPublicProperty(slug);
  } catch {
    notFound();
  }
  const faq = property.faq ?? [];
  return <main className="container max-w-3xl py-10 md:py-16">
    <Link className="text-sm font-bold text-emerald-900 underline underline-offset-4" href={`/p/${encodeURIComponent(slug)}`}>{t("cabin.back", { name: property.name })}</Link>
    <p className="eyebrow mt-6">{t("contact.eyebrow")}</p>
    <h1 className="mt-2 text-3xl font-bold text-emerald-950">{property.name}</h1>
    <section className="card mt-7 p-6 md:p-8">
      <p className="text-stone-600">{property.location}</p>
      {property.publicEmail || property.publicPhone
        ? <ul className="mt-4 grid gap-2">
          {property.publicEmail && <li>{t("contact.email")}<a className="font-bold text-emerald-900 underline underline-offset-4" href={`mailto:${property.publicEmail}`}>{property.publicEmail}</a></li>}
          {property.publicPhone && <li>{t("contact.phone")}<a className="font-bold text-emerald-900 underline underline-offset-4" href={`tel:${property.publicPhone}`}>{property.publicPhone}</a></li>}
        </ul>
        : <p className="notice mt-4">{t("contact.none")}</p>}
    </section>
    <section className="mt-10">
      <h2 className="text-2xl font-bold text-emerald-950">{t("contact.faq")}</h2>
      {faq.length
        ? <div className="mt-4 grid gap-3">{faq.map((item, index) => <details key={`${item.question}-${index}`} className="card p-5">
          <summary className="cursor-pointer font-bold">{item.question}</summary>
          <p className="mt-3 whitespace-pre-wrap text-sm leading-6 text-stone-600">{item.answer}</p>
        </details>)}</div>
        : <p className="notice mt-4">{t("contact.noFaq")}</p>}
    </section>
  </main>;
}
